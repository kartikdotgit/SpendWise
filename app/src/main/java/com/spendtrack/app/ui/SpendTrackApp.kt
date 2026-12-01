package com.spendtrack.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import com.spendtrack.app.ui.spending.DateFilterType
import com.spendtrack.app.ui.spending.TransactionDateFilter
import com.spendtrack.app.ui.spending.TransactionKindFilter
import com.spendtrack.app.ui.spending.TransactionAmountRange
import com.spendtrack.app.ui.spending.CustomDateRangeDialog
import com.spendtrack.app.ui.spending.MonthSelectorDialog
import com.spendtrack.app.ui.dashboard.PendingBill
import com.spendtrack.app.ui.dashboard.CreditCardBillCalculator

import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import android.net.Uri
import com.spendtrack.app.data.local.*
import com.spendtrack.app.ui.transactions.AddTransactionScreen
import com.spendtrack.app.ui.fd.FixedDepositsScreen
import com.spendtrack.app.ui.recurring.RecurringTransactionsScreen
import com.spendtrack.app.ui.theme.SpendTrackTheme
import com.spendtrack.app.ui.theme.AppThemeMode
import com.spendtrack.app.ui.theme.ThemePreferences
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.charts.SpendingAnalyticsCard
import com.spendtrack.app.ui.dashboard.DashboardSkeleton
import com.spendtrack.app.ui.dashboard.DashboardUiState
import com.spendtrack.app.ui.dashboard.DashboardViewModel
import com.spendtrack.app.ui.components.ExpressiveConnectedButtonGroup
import com.spendtrack.app.ui.components.ExpressiveDateButton
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveSectionTitle
import com.spendtrack.app.ui.components.ExpressiveSelectionField
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.components.ExpressiveWavyProgressBar
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.spendtrack.app.ui.dashboard.NetWorthBreakdownScreen
import com.spendtrack.app.ui.dashboard.NetWorthCalculator
import com.spendtrack.app.ui.dashboard.SavingsCalculator
import com.spendtrack.app.ui.dashboard.TopBudgetsCalculator
import com.spendtrack.app.ui.dashboard.TopBudgetCategoryCard
import com.spendtrack.app.ui.dashboard.TopBudgetCategoriesEmptyCard
import com.spendtrack.app.ui.ledger.PersonalLedgerCalculator
import com.spendtrack.app.ui.ledger.PersonLedgerSummary
import com.spendtrack.app.ui.ledger.SettlementTransactionMatcher
import com.spendtrack.app.notifications.AllowlistedApps
import com.spendtrack.app.notifications.DraftNotificationHelper
import com.spendtrack.app.notifications.NotificationAutoDraftPreferences
import com.spendtrack.app.ui.notifications.NotificationAutoDraftSettingsScreen
import com.spendtrack.app.ui.notifications.PendingDraftsBanner
import com.spendtrack.app.ui.notifications.TestParserSandboxScreen
import com.spendtrack.app.ui.notifications.TransactionDraftsScreen
import com.spendtrack.app.ui.components.ExpressiveCountBadge
import com.spendtrack.app.ui.components.ExpressiveSettingsGroupCard
import com.spendtrack.app.ui.components.ExpressiveSettingsRow
import com.spendtrack.app.ui.components.ExpressiveSettingsSectionHeader
import com.spendtrack.app.ui.components.expressiveSegmentShape
import com.spendtrack.app.ui.screens.AboutScreen
import com.spendtrack.app.ui.screens.AppearanceScreen
import com.spendtrack.app.ui.screens.BiometricLockScreen
import com.spendtrack.app.ui.screens.DataHealthAuditScreen
import com.spendtrack.app.ui.screens.DataScreen
import com.spendtrack.app.ui.screens.RemindersScreen
import androidx.compose.material.icons.outlined.HealthAndSafety
import com.spendtrack.app.data.repository.InterestBackfillPreview
import com.spendtrack.app.data.repository.InterestBackfillResult
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect

private enum class Overlay { NONE, TRANSACTION, EDIT_TRANSACTION, ACCOUNTS, CATEGORIES, BUDGETS, DATA, DATA_HEALTH_AUDIT, REMINDERS, APPEARANCE, ABOUT, ADD_LOAN, ADD_OWED, CARD_PAYMENT, LOAN_OWED_CHOOSER, FIXED_DEPOSITS, RECURRING_TRANSACTIONS, IMPORT_STATEMENT, SHARED_EXPENSES, PERSON_LEDGER_DETAIL, NET_WORTH_BREAKDOWN, TRANSACTION_DRAFTS, EDIT_DRAFT, NOTIFICATION_AUTO_DRAFT, TEST_PARSER_SANDBOX }

@Composable
fun SpendTrackApp(
    viewModel: FinanceViewModel = viewModel(),
    isAppLocked: Boolean = false,
    onUnlockRequest: () -> Unit = {},
    biometricEnabled: Boolean = false,
    onBiometricPreferenceChange: (Boolean) -> Unit = {},
    restoreBackupUri: Uri? = null,
    onRestoreBackupUriConsumed: () -> Unit = {},
    onPickRestoreBackup: () -> Unit = {},
    onCreateBackup: (String) -> Unit = {},
    selectedStatementUris: List<Uri> = emptyList(),
    onStatementUrisConsumed: () -> Unit = {},
    onPickStatementFiles: () -> Unit = {},
    widgetAction: String? = null,
    onWidgetActionConsumed: () -> Unit = {},
    draftDeepLinkDraftId: Long? = null
) {
    val context = LocalContext.current
    var themeMode by rememberSaveable { mutableStateOf(ThemePreferences.mode(context)) }
    var trueBlack by rememberSaveable { mutableStateOf(ThemePreferences.isTrueBlackEnabled(context)) }
    var defaultAccountId by rememberSaveable { mutableStateOf(DefaultAccountPreferences.getDefaultAccountId(context)) }
    val selectDefaultAccount: (Long?) -> Unit = { accountId ->
        defaultAccountId = accountId
        DefaultAccountPreferences.setDefaultAccountId(context, accountId)
    }
    val darkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    var route by rememberSaveable { mutableStateOf("home") }
    var previousRoute by rememberSaveable { mutableStateOf("home") }
    val reducedMotion = rememberReducedMotionEnabled()
    val topLevelPagerState = rememberPagerState(
        initialPage = topLevelIndexForRoute(route) ?: 0,
        pageCount = { topLevelDestinations.size }
    )
    val appCoroutineScope = rememberCoroutineScope()
    val selectTopLevelTab: (String) -> Unit = { targetRoute ->
        val targetIndex = topLevelIndexForRoute(targetRoute)
        if (targetIndex != null) {
            route = targetRoute
            appCoroutineScope.launch {
                topLevelPagerState.animateScrollToPage(
                    page = targetIndex,
                    animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.90f, stiffness = 600f)
                )
            }
        } else {
            route = targetRoute
        }
    }
    val jumpToRoute: (String) -> Unit = { targetRoute ->
        route = targetRoute
        val targetIndex = topLevelIndexForRoute(targetRoute)
        if (targetIndex != null) {
            appCoroutineScope.launch {
                topLevelPagerState.scrollToPage(targetIndex)
            }
        }
    }
    LaunchedEffect(topLevelPagerState) {
        snapshotFlow { topLevelPagerState.settledPage to topLevelPagerState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { (settledIndex, isScrolling) ->
                if (!isScrolling && isTopLevelTabRoute(route)) {
                    val settledRoute = topLevelRouteForIndex(settledIndex)
                    if (route != settledRoute) {
                        route = settledRoute
                    }
                }
            }
    }
    var overlay by rememberSaveable(stateSaver = run {
        androidx.compose.runtime.saveable.Saver(
            save = { it.name },
            restore = { name -> runCatching { Overlay.valueOf(name) }.getOrDefault(Overlay.NONE) }
        )
    }) { mutableStateOf(Overlay.NONE) }
    var transactionInitialType by rememberSaveable { mutableStateOf(TransactionType.EXPENSE) }
    var selectedCardPaymentCardId by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedCardPaymentAmount by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingDraftId by rememberSaveable { mutableLongStateOf(0L) }
    var editingDraftLinkPersonId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingDraftHasExplicitLinkChoice by rememberSaveable { mutableStateOf(false) }
    var draftEditReturnOverlay by rememberSaveable { mutableStateOf(Overlay.TRANSACTION_DRAFTS) }
    var autoDraftReturnOverlay by rememberSaveable { mutableStateOf(Overlay.NONE) }

    LaunchedEffect(isAppLocked, widgetAction, draftDeepLinkDraftId) {
        if (isAppLocked) return@LaunchedEffect
        when (widgetAction) {
            "add_expense" -> {
                transactionInitialType = TransactionType.EXPENSE
                overlay = Overlay.TRANSACTION
                onWidgetActionConsumed()
            }
            "add_income" -> {
                transactionInitialType = TransactionType.INCOME
                overlay = Overlay.TRANSACTION
                onWidgetActionConsumed()
            }
            "add_transfer" -> {
                transactionInitialType = TransactionType.TRANSFER
                overlay = Overlay.TRANSACTION
                onWidgetActionConsumed()
            }
            "add_transaction" -> {
                transactionInitialType = TransactionType.EXPENSE
                overlay = Overlay.TRANSACTION
                onWidgetActionConsumed()
            }
            "budgets" -> {
                overlay = Overlay.BUDGETS
                onWidgetActionConsumed()
            }
            "spending" -> {
                jumpToRoute("spending")
                onWidgetActionConsumed()
            }
            "accounts" -> {
                overlay = Overlay.NONE
                jumpToRoute("accounts")
                onWidgetActionConsumed()
            }
            DraftNotificationHelper.ACTION_OPEN_DRAFTS -> {
                overlay = Overlay.TRANSACTION_DRAFTS
                onWidgetActionConsumed()
            }
            DraftNotificationHelper.ACTION_EDIT_DRAFT -> {
                val targetDraftId = draftDeepLinkDraftId
                if (targetDraftId != null && targetDraftId > 0L) {
                    editingDraftId = targetDraftId
                    editingDraftLinkPersonId = null
                    editingDraftHasExplicitLinkChoice = false
                    draftEditReturnOverlay = Overlay.TRANSACTION_DRAFTS
                    overlay = Overlay.EDIT_DRAFT
                } else {
                    overlay = Overlay.TRANSACTION_DRAFTS
                }
                onWidgetActionConsumed()
            }
        }
    }
    var editingTransactionId by rememberSaveable { mutableLongStateOf(0L) }
    var selectedLedgerPersonKey by rememberSaveable { mutableStateOf<String?>(null) }
    var focusedTransactionId by rememberSaveable { mutableStateOf<Long?>(null) }
    var dashboardMonthStr by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val initialDashboardMonth = remember {
        runCatching { YearMonth.parse(dashboardMonthStr) }.getOrDefault(YearMonth.now())
    }
    val dashboardViewModel: DashboardViewModel = viewModel(
        factory = remember(context) {
            DashboardViewModel.provideFactory(context.applicationContext, initialDashboardMonth)
        }
    )
    val dashboardUiState by dashboardViewModel.uiState.collectAsState()
    val currentDashboardMonth = remember(dashboardMonthStr) {
        runCatching { YearMonth.parse(dashboardMonthStr) }.getOrDefault(YearMonth.now())
    }
    LaunchedEffect(currentDashboardMonth) {
        dashboardViewModel.selectMonth(currentDashboardMonth)
    }
    val dashboardListState = rememberLazyListState()
    val spendingListState = rememberLazyListState()
    val ledgerListState = rememberLazyListState()
    var dashboardModalOpen by remember { mutableStateOf(false) }
    var spendingModalOpen by remember { mutableStateOf(false) }
    var ledgerModalOpen by remember { mutableStateOf(false) }
    var spendingQuery by rememberSaveable { mutableStateOf("") }
    var spendingCategoryFilter by rememberSaveable { mutableStateOf<Long?>(null) }
    var spendingAccountFilter by rememberSaveable { mutableStateOf<Long?>(null) }
    var spendingKindFilter by rememberSaveable { mutableStateOf(TransactionKindFilter.ALL.name) }
    var spendingMinimumPaise by rememberSaveable { mutableStateOf<Long?>(null) }
    var spendingMaximumPaise by rememberSaveable { mutableStateOf<Long?>(null) }
    var spendingDateFilterType by rememberSaveable { mutableStateOf(DateFilterType.ALL_DATES.name) }
    var spendingCustomStartDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var spendingCustomEndDay by rememberSaveable { mutableStateOf<Long?>(null) }

    var floatingControlsHeightPx by remember { mutableIntStateOf(0) }
    val measuredControlsHeight = with(LocalDensity.current) { floatingControlsHeightPx.toDp() }
    val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val minControlsHeight = 72.dp + 12.dp + navBarsBottom
    val floatingControlsHeight = maxOf(measuredControlsHeight, minControlsHeight)
    val bottomContentPadding = floatingControlsHeight + 28.dp
    val accounts by viewModel.accounts.collectAsState()
    LaunchedEffect(accounts, defaultAccountId) {
        val currentDefaultId = defaultAccountId
        if (currentDefaultId != null && accounts.isNotEmpty() && accounts.none { it.id == currentDefaultId }) {
            selectDefaultAccount(null)
        }
    }
    val categories by viewModel.categories.collectAsState()
    val transactions by viewModel.transactions.collectAsState()
    val loans by viewModel.loans.collectAsState()
    val owed by viewModel.owed.collectAsState()
    val settlementAllocations by viewModel.settlementAllocations.collectAsState()
    val budgets by viewModel.budgets.collectAsState()
    val fixedDeposits by viewModel.fixedDeposits.collectAsState()
    val recurringTransactions by viewModel.recurringTransactions.collectAsState()
    val people by viewModel.people.collectAsState()
    val activePeople by viewModel.activePeople.collectAsState()
    val pendingDraftsState by viewModel.pendingDraftsState.collectAsState()
    val pendingDraftsLoaded = pendingDraftsState != null
    val pendingDrafts = pendingDraftsState.orEmpty()
    val pendingDraftCount by viewModel.pendingDraftCount.collectAsState()
    val mutedSenderRules by viewModel.mutedSenderRules.collectAsState()
    val merchantRules by viewModel.merchantRules.collectAsState()
    val recentListenerEvents by viewModel.recentListenerEvents.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(errorMessage) {
        errorMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearError()
        }
    }
    BackHandler(enabled = !isAppLocked && (overlay != Overlay.NONE || route != "home")) {
        when {
            overlay == Overlay.TEST_PARSER_SANDBOX -> overlay = Overlay.NOTIFICATION_AUTO_DRAFT
            overlay == Overlay.NOTIFICATION_AUTO_DRAFT -> overlay = autoDraftReturnOverlay
            overlay == Overlay.EDIT_DRAFT -> {
                editingDraftLinkPersonId = null
                editingDraftHasExplicitLinkChoice = false
                overlay = draftEditReturnOverlay
            }
            overlay != Overlay.NONE -> overlay = Overlay.NONE
            route == "settings" -> {
                val target = if (previousRoute == "settings" || previousRoute.isBlank()) "home" else previousRoute
                jumpToRoute(target)
            }
            route != "home" -> {
                if (isTopLevelTabRoute(route)) selectTopLevelTab("home") else jumpToRoute("home")
            }
        }
    }
    SpendTrackTheme(darkTheme = darkTheme, trueBlack = trueBlack) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize()) {
                if (isAppLocked) {
                    BiometricLockScreen(onUnlockRequest)
                } else {
            val activeOwedParticipants = remember(activePeople) { activePeople.map { it.name } }
            val effectiveOverlay = if (overlay == Overlay.LOAN_OWED_CHOOSER) Overlay.NONE else overlay
            AnimatedContent(
                targetState = effectiveOverlay,
                transitionSpec = { SpendTrackMotion.overlayTransition(reducedMotion) },
                label = "OverlayTransition",
            ) { currentOverlay ->
                when (currentOverlay) {
                    Overlay.TRANSACTION -> AddTransactionScreen(
                        accounts = accounts,
                        categories = categories,
                        initialType = transactionInitialType,
                        defaultAccountId = defaultAccountId,
                        onSaved = {
                            viewModel.addTransaction(it)
                            transactionInitialType = TransactionType.EXPENSE
                            overlay = Overlay.NONE
                        },
                        onCancel = {
                            transactionInitialType = TransactionType.EXPENSE
                            overlay = Overlay.NONE
                        },
                        onSaveRecurring = {
                            viewModel.addRecurringTransaction(it)
                            transactionInitialType = TransactionType.EXPENSE
                            overlay = Overlay.NONE
                        },
                        owedParticipants = activeOwedParticipants,
                        onCreatePerson = viewModel::createPerson
                    )
                    Overlay.EDIT_TRANSACTION -> transactions.find { it.id == editingTransactionId }?.let { transaction ->
                        val linkedSettlement = remember(owed, transaction.id) {
                            owed.firstOrNull { it.linkedTransactionId == transaction.id }
                        }
                        val linkedAllocations = remember(settlementAllocations, transaction.id) {
                            settlementAllocations.filter { it.settlementTransactionId == transaction.id }
                        }
                        val hasExistingLink = linkedSettlement != null || linkedAllocations.isNotEmpty()
                        AddTransactionScreen(
                            accounts = accounts,
                            categories = categories,
                            defaultAccountId = defaultAccountId,
                            onSaved = { viewModel.updateTransaction(it); overlay = Overlay.NONE },
                            onCancel = { overlay = Overlay.NONE },
                            initial = transaction,
                            onSaveRecurring = { viewModel.addRecurringTransaction(it); overlay = Overlay.NONE },
                            owedParticipants = activeOwedParticipants,
                            onCreatePerson = viewModel::createPerson,
                            people = people,
                            owedEntries = owed,
                            linkedSettlement = linkedSettlement,
                            linkedSettlementAllocations = linkedAllocations,
                            onUnlinkSettlement = { txId -> viewModel.unlinkTransactionFromSettlement(txId) },
                            onSavedWithSettlementLink = { updatedTx, targetPersonId ->
                                if (targetPersonId != null && !hasExistingLink) {
                                    viewModel.updateTransactionAndLinkSettlement(updatedTx, targetPersonId)
                                } else {
                                    viewModel.updateTransaction(updatedTx)
                                }
                                overlay = Overlay.NONE
                            }
                        )
                    }
                    Overlay.ACCOUNTS -> AccountsScreen(
                        accounts = accounts,
                        defaultAccountId = defaultAccountId,
                        onSetDefaultAccount = selectDefaultAccount,
                        onBack = { overlay = Overlay.NONE },
                        onAdd = { name, card, opening, lastFour, limit, cycle, due, minBal -> viewModel.addAccount(name, card, opening, lastFour, limit, cycle, due, minBal) },
                        onUpdate = viewModel::updateAccount,
                        onDelete = viewModel::deleteAccount,
                        onPayCard = { card -> selectedCardPaymentCardId = card.id; overlay = Overlay.CARD_PAYMENT },
                        onPreviewBackfillInterest = viewModel::previewMissingDailyInterest,
                        onApplyBackfillInterest = viewModel::recalculateAndBackfillInterest,
                    )
                    Overlay.CATEGORIES -> CategoriesScreen(categories, onBack = { overlay = Overlay.NONE }, onAdd = { name, inc, rec -> viewModel.addCategory(name, inc, recordAsIncome = rec) }, onUpdate = viewModel::updateCategory, onDelete = viewModel::deleteCategory)
                    Overlay.BUDGETS -> BudgetsScreen(budgets, categories, transactions, onBack = { overlay = Overlay.NONE }, onSave = viewModel::saveBudget, onDelete = viewModel::deleteBudget, ensureMonth = viewModel::ensureBudgetMonth)
                    Overlay.DATA -> DataScreen(
                        viewModel = viewModel,
                        restoreBackupUri = restoreBackupUri,
                        onRestoreBackupUriConsumed = onRestoreBackupUriConsumed,
                        onPickRestoreBackup = onPickRestoreBackup,
                        onCreateBackup = onCreateBackup,
                        onBack = { overlay = Overlay.NONE },
                        onImportStatement = { overlay = Overlay.IMPORT_STATEMENT },
                        onOpenDataHealthAudit = { overlay = Overlay.DATA_HEALTH_AUDIT },
                    )
                    Overlay.DATA_HEALTH_AUDIT -> DataHealthAuditScreen(
                        viewModel = viewModel,
                        onCreateBackup = onCreateBackup,
                        onBack = { overlay = Overlay.NONE },
                    )
                    Overlay.REMINDERS -> RemindersScreen(onBack = { overlay = Overlay.NONE })
                    Overlay.APPEARANCE -> AppearanceScreen(
                        themeMode = themeMode,
                        trueBlack = trueBlack,
                        onThemeModeChange = { themeMode = it; ThemePreferences.setMode(context, it) },
                        onTrueBlackChange = { trueBlack = it; ThemePreferences.setTrueBlackEnabled(context, it) },
                        onBack = { overlay = Overlay.NONE }
                    )
                    Overlay.ABOUT -> AboutScreen(onBack = { overlay = Overlay.NONE })
                    Overlay.ADD_LOAN -> AddLoanScreen(onBack = { overlay = Overlay.NONE }, onSave = { viewModel.addLoan(it); overlay = Overlay.NONE })
                    Overlay.ADD_OWED -> AddOwedScreen(people = activePeople, onBack = { overlay = Overlay.NONE }, onSave = { viewModel.addOwed(it); overlay = Overlay.NONE })
                    Overlay.CARD_PAYMENT -> CardPaymentScreen(
                        accounts = accounts,
                        transactions = transactions,
                        initialCardId = selectedCardPaymentCardId,
                        initialAmountPaise = selectedCardPaymentAmount,
                        onBack = {
                            selectedCardPaymentCardId = null
                            selectedCardPaymentAmount = null
                            overlay = Overlay.NONE
                        },
                        onPay = { cardId, sourceId, amount ->
                            viewModel.payCard(cardId, sourceId, amount, LocalDate.now().toEpochDay())
                            selectedCardPaymentCardId = null
                            selectedCardPaymentAmount = null
                            overlay = Overlay.NONE
                        }
                    )
                    Overlay.FIXED_DEPOSITS -> FixedDepositsScreen(
                        fixedDeposits = fixedDeposits,
                        accounts = accounts,
                        onBack = { overlay = Overlay.NONE },
                        onAdd = { name, accountId, principal, rate, start, maturity, maturityAmount, desc, freq, isExisting ->
                            viewModel.addFixedDeposit(name, accountId, principal, rate, start, maturity, maturityAmount, desc, freq, isExisting)
                        },
                        onUpdate = viewModel::updateFixedDeposit,
                        onDelete = viewModel::deleteFixedDeposit,
                        onMature = viewModel::matureFixedDeposit
                    )
                    Overlay.RECURRING_TRANSACTIONS -> RecurringTransactionsScreen(
                        recurringTransactions = recurringTransactions,
                        accounts = accounts,
                        categories = categories,
                        onBack = { overlay = Overlay.NONE },
                        onAddNew = { transactionInitialType = TransactionType.EXPENSE; overlay = Overlay.TRANSACTION },
                        onToggleEnable = viewModel::toggleRecurringTransaction,
                        onUpdate = viewModel::updateRecurringTransaction,
                        onDelete = viewModel::deleteRecurringTransaction
                    )
                    Overlay.IMPORT_STATEMENT -> {
                        val ctx = LocalContext.current
                        val importRepo = remember { com.spendtrack.app.importer.repository.ImportRepository(DatabaseProvider.get(ctx)) }
                        val parsers = remember {
                            mapOf(
                                com.spendtrack.app.importer.detector.StatementFormat.HDFC_SAVINGS to com.spendtrack.app.importer.parser.HdfcSavingsParser(),
                                com.spendtrack.app.importer.detector.StatementFormat.ICICI_SAVINGS to com.spendtrack.app.importer.parser.IciciSavingsParser(),
                                com.spendtrack.app.importer.detector.StatementFormat.ICICI_CREDIT_CARD to com.spendtrack.app.importer.parser.IciciCreditCardParser(),
                                com.spendtrack.app.importer.detector.StatementFormat.SLICE_SAVINGS to com.spendtrack.app.importer.parser.SliceSavingsParser(),
                                com.spendtrack.app.importer.detector.StatementFormat.SLICE_CREDIT_CARD to com.spendtrack.app.importer.parser.SliceCreditCardParser(),
                                com.spendtrack.app.importer.detector.StatementFormat.SLICE_ATOM to com.spendtrack.app.importer.parser.SliceAtomParser(),
                                com.spendtrack.app.importer.detector.StatementFormat.SBI_SAVINGS to com.spendtrack.app.importer.parser.SbiSavingsParser(),
                                com.spendtrack.app.importer.detector.StatementFormat.KOTAK_SAVINGS to com.spendtrack.app.importer.parser.KotakSavingsParser()
                            )
                        }
                        val importViewModel: com.spendtrack.app.importer.ui.ImportViewModel = viewModel(
                            factory = object : androidx.lifecycle.ViewModelProvider.Factory {
                                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                                    @Suppress("UNCHECKED_CAST")
                                    return com.spendtrack.app.importer.ui.ImportViewModel(importRepo, parsers) as T
                                }
                            }
                        )
                        com.spendtrack.app.importer.ui.ImportScreen(
                            viewModel = importViewModel,
                            accounts = accounts,
                            categories = categories,
                            existingTransactions = transactions,
                            selectedUris = selectedStatementUris,
                            onSelectedUrisConsumed = onStatementUrisConsumed,
                            onPickFiles = onPickStatementFiles,
                            onBack = { overlay = Overlay.NONE }
                        )
                    }
                    Overlay.SHARED_EXPENSES -> SharedExpensesPeopleScreen(
                        people = people,
                        transactions = transactions,
                        recurringTransactions = recurringTransactions,
                        owed = owed,
                        bottomContentPadding = 0.dp,
                        onBack = { overlay = Overlay.NONE },
                        onCreate = viewModel::createPerson,
                        onRename = viewModel::renamePerson,
                        onSetActive = viewModel::setPersonActive,
                        onDelete = viewModel::deletePerson
                    )
                    Overlay.PERSON_LEDGER_DETAIL -> {
                        val personSummary = remember(owed, settlementAllocations, selectedLedgerPersonKey) {
                            PersonalLedgerCalculator.consolidateByPerson(owed, settlementAllocations)
                                .firstOrNull { it.normalizedName == selectedLedgerPersonKey }
                        }
                        val personEntity = remember(people, selectedLedgerPersonKey) {
                            selectedLedgerPersonKey?.let { key ->
                                people.firstOrNull { it.normalizedName == key }
                            }
                        }
                        if (personSummary != null) {
                            PersonLedgerDetailScreen(
                                summary = personSummary,
                                personId = personEntity?.id,
                                owedEntries = owed,
                                settlementAllocations = settlementAllocations,
                                transactions = transactions,
                                accounts = accounts,
                                bottomContentPadding = 0.dp,
                                onBack = { overlay = Overlay.NONE },
                                onUpdateOwed = viewModel::updateOwed,
                                onDeleteOwed = viewModel::deleteOwed,
                                onSettleOwed = { owedId, amount, accId -> viewModel.settleOwed(owedId, amount, accId) },
                                onSettlePersonNet = { personKey, amount, accId -> viewModel.settlePersonNet(personKey, amount, accId) },
                                onLinkExistingTransaction = { txId, targetPersonId ->
                                    viewModel.linkTransactionToSettlement(txId, targetPersonId, excludeFromCalculations = true)
                                },
                                onUnlinkSettlement = { txId ->
                                    viewModel.unlinkTransactionFromSettlement(txId)
                                },
                                onSquareOffPerson = viewModel::squareOffPerson,
                                onNavigateToOriginalTransaction = { txId ->
                                    val targetTx = transactions.firstOrNull { it.id == txId }
                                    if (targetTx != null) {
                                        val currentDateFilter = TransactionDateFilter(
                                            type = runCatching { DateFilterType.valueOf(spendingDateFilterType) }.getOrDefault(DateFilterType.ALL_DATES),
                                            customStartDateEpochDay = spendingCustomStartDay,
                                            customEndDateEpochDay = spendingCustomEndDay
                                        )
                                        val currentKind = runCatching { TransactionKindFilter.valueOf(spendingKindFilter) }.getOrDefault(TransactionKindFilter.ALL)
                                        val currentlyVisible = TransactionDateFilter.filterTransactions(
                                            transactions = transactions,
                                            categoryFilter = spendingCategoryFilter,
                                            dateFilter = currentDateFilter,
                                            query = spendingQuery,
                                            categories = categories,
                                            accounts = accounts,
                                            accountFilter = spendingAccountFilter,
                                            kindFilter = currentKind,
                                            amountRange = TransactionAmountRange(spendingMinimumPaise, spendingMaximumPaise)
                                        ).any { it.id == txId }
                                        if (!currentlyVisible) {
                                            spendingQuery = ""
                                            spendingCategoryFilter = null
                                            spendingAccountFilter = null
                                            spendingKindFilter = TransactionKindFilter.ALL.name
                                            spendingMinimumPaise = null
                                            spendingMaximumPaise = null
                                            spendingDateFilterType = DateFilterType.ALL_DATES.name
                                            spendingCustomStartDay = null
                                            spendingCustomEndDay = null
                                        }
                                        focusedTransactionId = txId
                                        overlay = Overlay.NONE
                                        jumpToRoute("spending")
                                    }
                                }
                            )
                        } else {
                            LaunchedEffect(Unit) { overlay = Overlay.NONE }
                        }
                    }
                    Overlay.NET_WORTH_BREAKDOWN -> {
                        val currentDashboardMonth = remember(dashboardMonthStr) {
                            runCatching { YearMonth.parse(dashboardMonthStr) }.getOrDefault(YearMonth.now())
                        }
                        val breakdown = remember(accounts, transactions, fixedDeposits, loans, owed, currentDashboardMonth) {
                            NetWorthCalculator.calculate(
                                accounts = accounts,
                                transactions = transactions,
                                fixedDeposits = fixedDeposits,
                                loans = loans,
                                owed = owed,
                                selectedMonth = currentDashboardMonth
                            )
                        }
                        NetWorthBreakdownScreen(
                            breakdown = breakdown,
                            onBack = { overlay = Overlay.NONE }
                        )
                    }
                    Overlay.TRANSACTION_DRAFTS -> TransactionDraftsScreen(
                        drafts = pendingDrafts,
                        accounts = accounts,
                        categories = categories,
                        defaultAccountId = defaultAccountId,
                        people = people,
                        owed = owed,
                        onBack = { overlay = Overlay.NONE },
                        onOpenSettings = {
                            autoDraftReturnOverlay = Overlay.TRANSACTION_DRAFTS
                            overlay = Overlay.NOTIFICATION_AUTO_DRAFT
                        },
                        onApprove = { draftId, linkPersonId ->
                            val target = pendingDrafts.find { it.id == draftId }
                            val isIncompleteTransfer = target != null &&
                                target.type == TransactionType.TRANSFER &&
                                (
                                    target.matchedAccountId == null ||
                                        target.destinationAccountId == null ||
                                        target.matchedAccountId == target.destinationAccountId
                                    )
                            if (isIncompleteTransfer) {
                                editingDraftId = target.id
                                editingDraftLinkPersonId = null
                                editingDraftHasExplicitLinkChoice = true
                                draftEditReturnOverlay = Overlay.TRANSACTION_DRAFTS
                                overlay = Overlay.EDIT_DRAFT
                            } else {
                                viewModel.approveDraft(draftId, defaultAccountId, linkPersonId)
                            }
                        },
                        onEdit = { draft, linkPersonId ->
                            editingDraftId = draft.id
                            editingDraftLinkPersonId = linkPersonId
                            editingDraftHasExplicitLinkChoice = true
                            draftEditReturnOverlay = Overlay.TRANSACTION_DRAFTS
                            overlay = Overlay.EDIT_DRAFT
                        },
                        onDismiss = viewModel::dismissDraft,
                        onIgnoreSimilar = viewModel::ignoreSimilarAlerts
                    )
                    Overlay.EDIT_DRAFT -> {
                        val draft = pendingDrafts.find { it.id == editingDraftId }
                        if (draft != null) {
                            val prefillAccountId = if (draft.type == TransactionType.TRANSFER) {
                                draft.matchedAccountId ?: 0L
                            } else {
                                draft.matchedAccountId ?: defaultAccountId ?: accounts.firstOrNull { !it.isCreditCard }?.id ?: accounts.firstOrNull()?.id ?: 0L
                            }
                            val prefillEpochDay = remember(draft.id) {
                                Instant.ofEpochMilli(draft.postedAt)
                                    .atZone(ZoneId.systemDefault())
                                    .toLocalDate()
                                    .toEpochDay()
                            }
                            val prefillTransaction = remember(draft.id) {
                                TransactionEntity(
                                    id = 0L,
                                    dateEpochDay = prefillEpochDay,
                                    description = draft.merchantName,
                                    amountPaise = draft.amountPaise,
                                    categoryId = draft.suggestedCategoryId ?: 0L,
                                    accountId = prefillAccountId,
                                    type = draft.type,
                                    destinationAccountId = draft.destinationAccountId
                                )
                            }
                            AddTransactionScreen(
                                accounts = accounts,
                                categories = categories,
                                initial = prefillTransaction,
                                initialType = draft.type,
                                defaultAccountId = defaultAccountId,
                                onSaved = { editedTx ->
                                    viewModel.approveDraftWithEditedTransaction(draft.id, editedTx, null)
                                    editingDraftLinkPersonId = null
                                    editingDraftHasExplicitLinkChoice = false
                                    overlay = draftEditReturnOverlay
                                },
                                onCancel = {
                                    editingDraftLinkPersonId = null
                                    editingDraftHasExplicitLinkChoice = false
                                    overlay = draftEditReturnOverlay
                                },
                                owedParticipants = activeOwedParticipants,
                                onCreatePerson = viewModel::createPerson,
                                draftId = draft.id,
                                originalNotificationTitle = draft.rawTitle,
                                originalNotificationText = draft.rawText,
                                originalNotificationApp = AllowlistedApps.mergedSourceDisplayName(
                                    draft.sourcePackage,
                                    draft.secondarySourcePackage
                                ),
                                originalNotificationRef = draft.utrOrRef,
                                people = people,
                                owedEntries = owed,
                                initialLinkPersonId = editingDraftLinkPersonId,
                                hasExplicitInitialLinkChoice = editingDraftHasExplicitLinkChoice,
                                onSavedWithSettlementLink = { editedTx, linkPersonId ->
                                    viewModel.approveDraftWithEditedTransaction(draft.id, editedTx, linkPersonId)
                                    editingDraftLinkPersonId = null
                                    editingDraftHasExplicitLinkChoice = false
                                    overlay = draftEditReturnOverlay
                                }
                            )
                        } else if (!pendingDraftsLoaded) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        } else {
                            LaunchedEffect(editingDraftId, pendingDraftsLoaded) { overlay = draftEditReturnOverlay }
                        }
                    }
                    Overlay.NOTIFICATION_AUTO_DRAFT -> NotificationAutoDraftSettingsScreen(
                        pendingDraftCount = pendingDraftCount,
                        mutedRules = mutedSenderRules,
                        merchantRules = merchantRules,
                        categories = categories,
                        onBack = { overlay = autoDraftReturnOverlay },
                        onOpenDrafts = { overlay = Overlay.TRANSACTION_DRAFTS },
                        onOpenTestParser = { overlay = Overlay.TEST_PARSER_SANDBOX },
                        onDeleteMutedRule = viewModel::deleteMutedRule,
                        onDeleteMerchantRule = viewModel::deleteMerchantRule
                    )
                    Overlay.TEST_PARSER_SANDBOX -> TestParserSandboxScreen(
                        recentListenerEvents = recentListenerEvents,
                        onRefreshListenerEvents = viewModel::refreshRecentListenerEvents,
                        onClearListenerEvents = viewModel::clearRecentListenerEvents,
                        onBack = { overlay = Overlay.NOTIFICATION_AUTO_DRAFT },
                        onEvaluate = { input, checkAllowlist, pkgEnabled, customSet, selfNames ->
                            viewModel.evaluateSandbox(
                                input = input,
                                checkPackageAllowlist = checkAllowlist,
                                isPackageEnabledInSettings = pkgEnabled,
                                customAllowlistedPackages = customSet,
                                selfTransferNames = selfNames
                            )
                        }
                    )
                    else -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                        val transitionRoute = if (isTopLevelTabRoute(route)) TOP_LEVEL_PAGER_ROUTE else route
                        AnimatedContent(
                            targetState = transitionRoute,
                            transitionSpec = {
                                SpendTrackMotion.routeTransition(initialState, targetState, reducedMotion)
                                    .using(SizeTransform(clip = false))
                            },
                            label = "RouteTransition",
                        ) { currentRoute ->
                            when (currentRoute) {
                                TOP_LEVEL_PAGER_ROUTE -> {
                                    val canSwipeTabs = !isAppLocked &&
                                        overlay == Overlay.NONE &&
                                        isTopLevelTabRoute(route) &&
                                        !dashboardModalOpen &&
                                        !spendingModalOpen &&
                                        !ledgerModalOpen
                                    HorizontalPager(
                                        state = topLevelPagerState,
                                        modifier = Modifier.fillMaxSize(),
                                        beyondViewportPageCount = 1,
                                        userScrollEnabled = canSwipeTabs,
                                    ) { page ->
                                        when (topLevelRouteForIndex(page)) {
                                            "home" -> Dashboard(
                                                uiState = dashboardUiState,
                                                bottomContentPadding = bottomContentPadding,
                                                listState = dashboardListState,
                                                onMonthSelected = { newMonth ->
                                                    dashboardMonthStr = newMonth.toString()
                                                    dashboardViewModel.selectMonth(newMonth)
                                                },
                                                onOpenNetWorthBreakdown = { overlay = Overlay.NET_WORTH_BREAKDOWN },
                                                onPayCard = { bill ->
                                                    selectedCardPaymentCardId = bill.card.id
                                                    selectedCardPaymentAmount = bill.statementAmountPaise
                                                    overlay = Overlay.CARD_PAYMENT
                                                },
                                                onSettings = {
                                                    previousRoute = topLevelRouteForIndex(topLevelPagerState.currentPage)
                                                    overlay = Overlay.NONE
                                                    route = "settings"
                                                },
                                                onOpenDrafts = { overlay = Overlay.TRANSACTION_DRAFTS },
                                                onModalVisibilityChange = { dashboardModalOpen = it }
                                            )
                                            "spending" -> {
                                                val currentFilterType = runCatching { DateFilterType.valueOf(spendingDateFilterType) }.getOrDefault(DateFilterType.ALL_DATES)
                                                val currentDateFilter = TransactionDateFilter(
                                                    type = currentFilterType,
                                                    customStartDateEpochDay = spendingCustomStartDay,
                                                    customEndDateEpochDay = spendingCustomEndDay
                                                )
                                                val currentKindFilter = runCatching { TransactionKindFilter.valueOf(spendingKindFilter) }
                                                    .getOrDefault(TransactionKindFilter.ALL)
                                                Spending(
                                                    transactions = transactions,
                                                    categories = categories,
                                                    accounts = accounts,
                                                    owed = owed,
                                                    remove = viewModel::deleteTransaction,
                                                    bottomContentPadding = bottomContentPadding,
                                                    listState = spendingListState,
                                                    query = spendingQuery,
                                                    onQueryChange = { spendingQuery = it },
                                                    categoryFilter = spendingCategoryFilter,
                                                    onCategoryFilterChange = { spendingCategoryFilter = it },
                                                    accountFilter = spendingAccountFilter,
                                                    onAccountFilterChange = { spendingAccountFilter = it },
                                                    kindFilter = currentKindFilter,
                                                    onKindFilterChange = { spendingKindFilter = it.name },
                                                    amountRange = TransactionAmountRange(spendingMinimumPaise, spendingMaximumPaise),
                                                    onAmountRangeChange = { spendingMinimumPaise = it.minimumPaise; spendingMaximumPaise = it.maximumPaise },
                                                    dateFilter = currentDateFilter,
                                                    onDateFilterChange = { newFilter ->
                                                        spendingDateFilterType = newFilter.type.name
                                                        spendingCustomStartDay = newFilter.customStartDateEpochDay
                                                        spendingCustomEndDay = newFilter.customEndDateEpochDay
                                                    },
                                                    onEdit = { editingTransactionId = it.id; overlay = Overlay.EDIT_TRANSACTION },
                                                    onSettings = {
                                                        previousRoute = topLevelRouteForIndex(topLevelPagerState.currentPage)
                                                        overlay = Overlay.NONE
                                                        route = "settings"
                                                    },
                                                    focusedTransactionId = focusedTransactionId,
                                                    onFocusedTransactionConsumed = { focusedTransactionId = null },
                                                    pendingDraftCount = pendingDraftCount,
                                                    onOpenDrafts = { overlay = Overlay.TRANSACTION_DRAFTS },
                                                    onModalVisibilityChange = { spendingModalOpen = it }
                                                )
                                            }
                                            else -> LoansOwed(
                                                loans = loans,
                                                owed = owed,
                                                settlementAllocations = settlementAllocations,
                                                accounts = accounts,
                                                transactions = transactions,
                                                bottomContentPadding = bottomContentPadding,
                                                listState = ledgerListState,
                                                onUpdateLoan = viewModel::updateLoan,
                                                onDeleteLoan = viewModel::deleteLoan,
                                                onRepayLoan = { loanId, accId, amount -> viewModel.repayLoan(loanId, accId, amount) },
                                                onOpenPersonLedger = { personKey ->
                                                    selectedLedgerPersonKey = personKey
                                                    overlay = Overlay.PERSON_LEDGER_DETAIL
                                                },
                                                onSquareOffPerson = viewModel::squareOffPerson,
                                                onSettings = {
                                                    previousRoute = topLevelRouteForIndex(topLevelPagerState.currentPage)
                                                    overlay = Overlay.NONE
                                                    route = "settings"
                                                },
                                                onModalVisibilityChange = { ledgerModalOpen = it }
                                            )
                                        }
                                    }
                                }
                                "accounts" -> AccountsScreen(
                                    accounts = accounts,
                                    bottomContentPadding = bottomContentPadding,
                                    defaultAccountId = defaultAccountId,
                                    onSetDefaultAccount = selectDefaultAccount,
                                    onBack = { jumpToRoute("home") },
                                    onAdd = { name, card, opening, lastFour, limit, cycle, due, minBal ->
                                        viewModel.addAccount(name, card, opening, lastFour, limit, cycle, due, minBal)
                                    },
                                    onUpdate = viewModel::updateAccount,
                                    onDelete = viewModel::deleteAccount,
                                    onPayCard = { card -> selectedCardPaymentCardId = card.id; overlay = Overlay.CARD_PAYMENT },
                                    onPreviewBackfillInterest = viewModel::previewMissingDailyInterest,
                                    onApplyBackfillInterest = viewModel::recalculateAndBackfillInterest,
                                    onSettings = {
                                        previousRoute = route
                                        overlay = Overlay.NONE
                                        route = "settings"
                                    }
                                )
                                else -> {
                                    val activeFdCount = remember(fixedDeposits) { fixedDeposits.count { it.status == FixedDepositStatus.ACTIVE } }
                                    val activeRecurringCount = remember(recurringTransactions) { recurringTransactions.count { it.isEnabled } }
                                    Settings(
                                        accounts.size,
                                        categories.size,
                                        activeFdCount,
                                        activeRecurringCount,
                                        bottomContentPadding,
                                        onBack = {
                                            val target = if (previousRoute == "settings" || previousRoute.isBlank()) "home" else previousRoute
                                            overlay = Overlay.NONE
                                            jumpToRoute(target)
                                        },
                                        onAccounts = { overlay = Overlay.ACCOUNTS },
                                        onCategories = { overlay = Overlay.CATEGORIES },
                                        onFixedDeposits = { overlay = Overlay.FIXED_DEPOSITS },
                                        onRecurring = { overlay = Overlay.RECURRING_TRANSACTIONS },
                                        onBudgets = { overlay = Overlay.BUDGETS },
                                        onData = { overlay = Overlay.DATA },
                                        onDataHealthAudit = { overlay = Overlay.DATA_HEALTH_AUDIT },
                                        onImportStatement = { overlay = Overlay.IMPORT_STATEMENT },
                                        onReminders = { overlay = Overlay.REMINDERS },
                                        onAppearance = { overlay = Overlay.APPEARANCE },
                                        onAbout = { overlay = Overlay.ABOUT },
                                        onSharedExpenses = { overlay = Overlay.SHARED_EXPENSES },
                                        biometricEnabled = biometricEnabled,
                                        onBiometricPreferenceChange = onBiometricPreferenceChange,
                                        themeMode = themeMode,
                                        trueBlack = trueBlack,
                                        pendingDraftCount = pendingDraftCount,
                                        onNotificationAutoDraft = {
                                            autoDraftReturnOverlay = Overlay.NONE
                                            overlay = Overlay.NOTIFICATION_AUTO_DRAFT
                                        }
                                    )
                                }
                            }
                        }
                        if (overlay == Overlay.LOAN_OWED_CHOOSER) LoanOwedActionDialog(onLoan = { overlay = Overlay.ADD_LOAN }, onOwed = { overlay = Overlay.ADD_OWED }, onDismiss = { overlay = Overlay.NONE })
                        if (isTopLevelTabRoute(route) && overlay == Overlay.NONE) {
                            val activePagerRoute = topLevelRouteForIndex(topLevelPagerState.currentPage)
                            FloatingControls(
                                route = activePagerRoute,
                                pagerState = topLevelPagerState,
                                modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter).onSizeChanged { floatingControlsHeightPx = it.height },
                                changeRoute = selectTopLevelTab,
                            ) {
                                transactionInitialType = TransactionType.EXPENSE
                                overlay = if (activePagerRoute == "loans_owed") Overlay.LOAN_OWED_CHOOSER else Overlay.TRANSACTION
                            }
                        }
                    }
                }
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = bottomContentPadding)
                )
                }
            }
        }
    }
}
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun FloatingControls(
    route: String,
    pagerState: PagerState,
    modifier: Modifier = Modifier,
    changeRoute: (String) -> Unit,
    add: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()
    Layout(
        content = {
            // Measurable 0: Expressive Floating Navigation Pill (Home, Spending, Ledger)
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                tonalElevation = 6.dp,
                shadowElevation = 10.dp,
            ) {
                val pagerPosition = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                    .coerceIn(0f, (topLevelDestinations.size - 1).toFloat())
                val selectedTabIndex = pagerPosition.roundToInt().coerceIn(0, topLevelDestinations.lastIndex)
                val slotWidthDp = 54.dp
                val slotHeightDp = 46.dp
                val slotGapDp = 6.dp
                val slotPitchPx = with(LocalDensity.current) { (slotWidthDp + slotGapDp).toPx() }
                val indicatorTranslationPx = pagerPosition * slotPitchPx
                Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    // Composite-only sliding capsule indicator synced directly with pager scroll progress
                    Box(
                        modifier = Modifier
                            .size(width = slotWidthDp, height = slotHeightDp)
                            .graphicsLayer { translationX = indicatorTranslationPx }
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(slotGapDp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        topLevelDestinations.forEachIndexed { index, destination ->
                            val isSelected = selectedTabIndex == index
                            val contentColor by animateColorAsState(
                                targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                animationSpec = tween(
                                    durationMillis = if (reducedMotion) 140 else 160,
                                    easing = SpendTrackMotion.EaseOut,
                                ),
                                label = "TabContentColor",
                            )
                            val tabInteractionSource = remember { MutableInteractionSource() }
                            FilledIconButton(
                                onClick = {
                                    if (pagerState.currentPage != index || pagerState.isScrollInProgress || route != destination.route) {
                                        haptics.selection()
                                        changeRoute(destination.route)
                                    }
                                },
                                interactionSource = tabInteractionSource,
                                modifier = Modifier
                                    .size(width = slotWidthDp, height = slotHeightDp)
                                    .pressScale(tabInteractionSource, targetScale = SpendTrackMotion.ScaleButton),
                                shapes = IconButtonDefaults.shapes(),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = Color.Transparent,
                                    contentColor = contentColor,
                                ),
                            ) {
                                Icon(
                                    destination.icon,
                                    contentDescription = destination.label,
                                    modifier = Modifier.size(23.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Measurable 1: Independent Expressive FAB positioned immediately to the right of the centered pill
            val fabInteractionSource = remember { MutableInteractionSource() }
            FloatingActionButton(
                onClick = {
                    haptics.click()
                    add()
                },
                interactionSource = fabInteractionSource,
                modifier = Modifier
                    .size(72.dp)
                    .pressScale(fabInteractionSource, targetScale = SpendTrackMotion.ScaleIcon),
                shape = MaterialTheme.shapes.largeIncreased,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = FloatingActionButtonDefaults.elevation(
                    defaultElevation = 6.dp,
                    pressedElevation = 10.dp,
                ),
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "Add Transaction",
                    modifier = Modifier.size(30.dp),
                )
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 12.dp)
    ) { measurables, constraints ->
        val pillPlaceable = measurables[0].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val fabPlaceable = measurables[1].measure(constraints.copy(minWidth = 0, minHeight = 0))

        val layoutWidth = constraints.maxWidth
        val layoutHeight = maxOf(pillPlaceable.height, fabPlaceable.height)

        val preferredGapPx = 12.dp.roundToPx()
        val minGapPx = 8.dp.roundToPx()
        val minMarginPx = 12.dp.roundToPx()
        var gapPx = preferredGapPx
        var totalWidth = pillPlaceable.width + gapPx + fabPlaceable.width
        if (totalWidth > layoutWidth - 2 * minMarginPx) {
            gapPx = maxOf(minGapPx, layoutWidth - 2 * minMarginPx - pillPlaceable.width - fabPlaceable.width)
            totalWidth = pillPlaceable.width + gapPx + fabPlaceable.width
        }
        val groupStartX = ((layoutWidth - totalWidth) / 2).coerceAtLeast(minMarginPx)
        val pillX = groupStartX
        val fabX = groupStartX + pillPlaceable.width + gapPx
        val pillY = (layoutHeight - pillPlaceable.height) / 2
        val fabY = (layoutHeight - fabPlaceable.height) / 2

        layout(layoutWidth, layoutHeight) {
            pillPlaceable.placeRelative(pillX, pillY)
            fabPlaceable.placeRelative(fabX, fabY)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CreditCardBillAlertSection(
    pendingBills: List<PendingBill>,
    onPayCard: (PendingBill) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberSpendTrackHaptics()
    val pagerState = rememberPagerState(pageCount = { pendingBills.size })

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth(),
            pageSpacing = 12.dp
        ) { page ->
            val bill = pendingBills[page]
            val card = bill.card
            val payInteraction = remember { MutableInteractionSource() }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                )
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ExpressiveTonalIconBadge(
                                icon = Icons.Default.Payments,
                                contentDescription = null,
                                containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                                contentColor = MaterialTheme.colorScheme.error,
                                polygon = MaterialShapes.Cookie9Sided,
                                size = 42.dp,
                                iconSize = 20.dp
                            )
                            Column {
                                Text(
                                    text = card.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                val masked = card.maskedNumber.takeIf { it.isNotBlank() }?.let { "•••• $it" }
                                val startLabel = "${bill.prevStatementDate.dayOfMonth} ${bill.prevStatementDate.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH)}"
                                val endLabel = "${bill.currStatementDate.dayOfMonth} ${bill.currStatementDate.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH)}"
                                val cycleInfo = "$startLabel - $endLabel"
                                Text(
                                    text = listOfNotNull(masked, cycleInfo).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (pendingBills.size > 1) {
                            Surface(
                                shape = RoundedCornerShape(100),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "${page + 1}/${pendingBills.size}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold).tabular(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = "Next bill",
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column {
                            Text(
                                text = "Pending Bill Amount",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = money(bill.statementAmountPaise),
                                style = MaterialTheme.typography.titleLarge.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Button(
                            onClick = {
                                haptics.click()
                                onPayCard(bill)
                            },
                            shapes = ButtonDefaults.shapes(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            interactionSource = payInteraction,
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                            modifier = Modifier.pressScale(payInteraction)
                        ) {
                            Text(
                                text = "Pay Now",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        if (pendingBills.size > 1) {
            val reducedMotion = rememberReducedMotionEnabled()
            val dotCount = pendingBills.size
            val activeDotColor = MaterialTheme.colorScheme.error
            val inactiveDotColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            val totalWidthDp = ((dotCount - 1) * 13 + 22).dp
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(
                    modifier = Modifier.width(totalWidthDp).height(7.dp),
                ) {
                    val activeW = 22.dp.toPx()
                    val inactiveW = 7.dp.toPx()
                    val gapPx = 6.dp.toPx()
                    val cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f, size.height / 2f)
                    val pagePos = if (reducedMotion) {
                        pagerState.currentPage.toFloat()
                    } else {
                        (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                            .coerceIn(0f, (dotCount - 1).toFloat())
                    }
                    var cursorX = 0f
                    for (index in 0 until dotCount) {
                        val activeFactor = (1f - kotlin.math.abs(pagePos - index)).coerceIn(0f, 1f)
                        val dotW = inactiveW + (activeW - inactiveW) * activeFactor
                        drawRoundRect(
                            color = lerp(inactiveDotColor, activeDotColor, activeFactor),
                            topLeft = androidx.compose.ui.geometry.Offset(cursorX, 0f),
                            size = androidx.compose.ui.geometry.Size(dotW, size.height),
                            cornerRadius = cornerRadius,
                        )
                        cursorX += dotW + gapPx
                    }
                }
            }
        }
    }
}

@Composable private fun Dashboard(
    uiState: DashboardUiState,
    bottomContentPadding: Dp,
    listState: LazyListState = rememberLazyListState(),
    onMonthSelected: (YearMonth) -> Unit,
    onOpenNetWorthBreakdown: () -> Unit,
    onPayCard: (PendingBill) -> Unit,
    onSettings: () -> Unit,
    onOpenDrafts: () -> Unit = {},
    onModalVisibilityChange: (Boolean) -> Unit = {}
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val isReady = uiState is DashboardUiState.Ready
    Crossfade(
        targetState = isReady,
        animationSpec = tween(
            durationMillis = if (reducedMotion) SpendTrackMotion.DurationPress else SpendTrackMotion.DurationNormal,
            easing = SpendTrackMotion.EaseOut
        ),
        label = "DashboardHydrationCrossfade",
        modifier = Modifier.fillMaxSize()
    ) { ready ->
        if (!ready) {
            DashboardSkeleton(
                bottomContentPadding = bottomContentPadding,
                onSettings = onSettings,
                reducedMotion = reducedMotion
            )
        } else {
            val readyState = uiState as? DashboardUiState.Ready ?: return@Crossfade
            DashboardContent(
                state = readyState,
                bottomContentPadding = bottomContentPadding,
                listState = listState,
                onMonthSelected = onMonthSelected,
                onOpenNetWorthBreakdown = onOpenNetWorthBreakdown,
                onPayCard = onPayCard,
                onSettings = onSettings,
                onOpenDrafts = onOpenDrafts,
                onModalVisibilityChange = onModalVisibilityChange,
                reducedMotion = reducedMotion
            )
        }
    }
}

@Composable private fun DashboardContent(
    state: DashboardUiState.Ready,
    bottomContentPadding: Dp,
    listState: LazyListState = rememberLazyListState(),
    onMonthSelected: (YearMonth) -> Unit,
    onOpenNetWorthBreakdown: () -> Unit,
    onPayCard: (PendingBill) -> Unit,
    onSettings: () -> Unit,
    onOpenDrafts: () -> Unit = {},
    onModalVisibilityChange: (Boolean) -> Unit = {},
    reducedMotion: Boolean = rememberReducedMotionEnabled()
) {
    val haptics = rememberSpendTrackHaptics()
    val coroutineScope = rememberCoroutineScope()
    var showMonthPicker by remember { mutableStateOf(false) }

    LaunchedEffect(showMonthPicker) {
        onModalVisibilityChange(showMonthPicker)
    }
    DisposableEffect(Unit) {
        onDispose { onModalVisibilityChange(false) }
    }

    val selectedMonth = state.selectedMonth
    val isCurrentMonth = state.isCurrentMonth

    if (showMonthPicker) {
        MonthSelectorDialog(
            selectedMonth = selectedMonth,
            onDismiss = { showMonthPicker = false },
            onSelectMonth = { newMonth ->
                onMonthSelected(newMonth)
                showMonthPicker = false
            }
        )
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    coroutineScope.launch { listState.animateScrollToItem(0) }
                },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Dashboard",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    val today = remember { LocalDate.now() }
                    val isCurrentMonthBadge = selectedMonth == YearMonth.from(today)
                    val monthChipInteraction = remember { MutableInteractionSource() }
                    Surface(
                        onClick = {
                            haptics.selection()
                            showMonthPicker = true
                        },
                        interactionSource = monthChipInteraction,
                        shape = RoundedCornerShape(100),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.pressScale(monthChipInteraction)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            val dayOfWeek = today.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)
                            val dateText = if (isCurrentMonthBadge) {
                                "$dayOfWeek, ${today.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))}"
                            } else {
                                val shortDay = today.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH)
                                "${displayMonth(selectedMonth)} ($shortDay, ${today.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))})"
                            }
                            Text(
                                text = dateText,
                                style = MaterialTheme.typography.labelLarge.tabular(),
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Select Month",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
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
                        .size(44.dp)
                        .pressScale(settingsInteraction)
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                }
            }
        }
        item {
            SummaryCard(
                title = "Net Worth",
                value = money(state.netWorthBreakdown.netWorthPaise),
                sub = "",
                trend = state.netWorthBreakdown.trend,
                onClick = onOpenNetWorthBreakdown
            )
        }
        if (state.pendingDraftCount > 0) {
            item {
                PendingDraftsBanner(
                    pendingCount = state.pendingDraftCount,
                    onClick = onOpenDrafts
                )
            }
        }
        item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallMetric(if (isCurrentMonth) "This Month" else "Spending", money(state.monthSpendingPaise), Modifier.weight(1f).fillMaxHeight(), state.spendingTrend)
                SmallMetric("Income", money(state.monthIncomePaise), Modifier.weight(1f).fillMaxHeight(), state.incomeTrend)
            }
        }
        item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallMetric("Savings", money(state.availableSavingsPaise), Modifier.weight(1f).fillMaxHeight(), state.savingsTrend)
                SmallMetric("Card Dues", money(state.cardDuesPaise), Modifier.weight(1f).fillMaxHeight(), state.cardDuesTrend)
            }
        }
        if (state.pendingBills.isNotEmpty()) {
            item {
                CreditCardBillAlertSection(
                    pendingBills = state.pendingBills,
                    onPayCard = onPayCard
                )
            }
        }
        item {
            DailyTransactionBarChart(
                transactions = state.allTransactions,
                selectedMonth = selectedMonth,
                precomputedSeries = state.dailySpendingSeries,
                reducedMotion = reducedMotion
            )
        }
        item {
            ExpressiveSectionTitle(
                title = "Top Budgets",
                badgeText = if (state.topBudgets.isNotEmpty()) "${state.topBudgets.size}" else null
            )
        }
        if (state.topBudgets.isEmpty()) {
            item { TopBudgetCategoriesEmptyCard() }
        } else {
            items(state.topBudgets, key = { "top_budget_${it.categoryId}" }) { item ->
                TopBudgetCategoryCard(item)
            }
        }
        item {
            ExpressiveSectionTitle(
                title = "Recent Activity",
                badgeText = if (state.totalTransactionCount > 0) "${minOf(state.totalTransactionCount, 5)}" else null
            )
        }
        if (state.recentTransactions.isEmpty()) {
            item {
                ExpressiveEmptyStateCard(
                    title = "No Transactions Yet",
                    message = "Tap + to record your first transaction",
                    icon = Icons.Outlined.AccountBalanceWallet
                )
            }
        } else {
            items(state.recentTransactions, key = { "recent_tx_${it.id}" }) { t ->
                TransactionCard(
                    transaction = t,
                    accounts = state.accounts,
                    categories = state.categories,
                    accountMap = state.accountMap,
                    categoryMap = state.categoryMap
                )
            }
        }
    }
}

@Composable private fun Spending(
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    owed: List<OwedEntity> = emptyList(),
    remove: (Long) -> Unit,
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
    onModalVisibilityChange: (Boolean) -> Unit = {}
) {
    val haptics = rememberSpendTrackHaptics()
    val coroutineScope = rememberCoroutineScope()
    var categoryExpanded by remember { mutableStateOf(false) }
    var dateExpanded by remember { mutableStateOf(false) }
    var accountExpanded by remember { mutableStateOf(false) }
    var showCustomDateRangeDialog by remember { mutableStateOf(false) }
    var showAmountRangeDialog by remember { mutableStateOf(false) }
    var deletingLinkedTx by remember { mutableStateOf<Pair<TransactionEntity, OwedEntity>?>(null) }

    val hasModalOpen = categoryExpanded || dateExpanded || accountExpanded || showCustomDateRangeDialog || showAmountRangeDialog || deletingLinkedTx != null
    LaunchedEffect(hasModalOpen) {
        onModalVisibilityChange(hasModalOpen)
    }
    DisposableEffect(Unit) {
        onDispose { onModalVisibilityChange(false) }
    }
    var minimumAmountText by rememberSaveable(amountRange.minimumPaise) { mutableStateOf(amountRange.minimumPaise?.let(::formatPaiseInput).orEmpty()) }
    var maximumAmountText by rememberSaveable(amountRange.maximumPaise) { mutableStateOf(amountRange.maximumPaise?.let(::formatPaiseInput).orEmpty()) }
    val accountMap = remember(accounts) { accounts.associateBy { it.id } }
    val categoryMap = remember(categories) { categories.associateBy { it.id } }
    val linkedSettlementByTxId = remember(owed) {
        owed.filter { it.linkedTransactionId != null }.associateBy { it.linkedTransactionId!! }
    }

    val visible = remember(transactions, query, categoryFilter, accountFilter, kindFilter, amountRange, dateFilter, categories, accounts) {
        TransactionDateFilter.filterTransactions(
            transactions = transactions,
            categoryFilter = categoryFilter,
            dateFilter = dateFilter,
            query = query,
            categories = categories,
            accounts = accounts,
            accountFilter = accountFilter,
            kindFilter = kindFilter,
            amountRange = amountRange
        )
    }
    val today = remember { LocalDate.now() }
    val currentWeekMondayEpoch = remember(today) {
        today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)).toEpochDay()
    }
    val isAllDatesFilter = dateFilter.type == DateFilterType.ALL_DATES
    val hasActiveFilter = query.isNotBlank() ||
        categoryFilter != null ||
        accountFilter != null ||
        kindFilter != TransactionKindFilter.ALL ||
        amountRange.isActive ||
        dateFilter.type != DateFilterType.ALL_DATES
    var weeksBack by rememberSaveable { mutableIntStateOf(0) }
    var loadAll by rememberSaveable { mutableStateOf(false) }
    val currentFocusedId by rememberUpdatedState(focusedTransactionId)
    LaunchedEffect(query, categoryFilter, accountFilter, kindFilter, amountRange, dateFilter) {
        if (currentFocusedId == null) {
            weeksBack = 0
            loadAll = false
        }
    }
    LaunchedEffect(focusedTransactionId) {
        if (focusedTransactionId != null) {
            loadAll = true
        }
    }
    val minEpochToShow = remember(currentWeekMondayEpoch, weeksBack) {
        LocalDate.ofEpochDay(currentWeekMondayEpoch).minusWeeks(weeksBack.toLong()).toEpochDay()
    }
    val displayedItems = remember(visible, minEpochToShow, isAllDatesFilter, loadAll) {
        if (loadAll || !isAllDatesFilter) visible
        else visible.filter { it.dateEpochDay >= minEpochToShow }
    }
    val hasOlderTransactions = remember(visible, minEpochToShow, isAllDatesFilter, loadAll) {
        !loadAll && isAllDatesFilter && visible.any { it.dateEpochDay < minEpochToShow }
    }
    val canQuickRevealPast = displayedItems.isEmpty() && visible.isNotEmpty() && hasActiveFilter && visible.size < 10
    LaunchedEffect(focusedTransactionId, displayedItems, pendingDraftCount) {
        val targetId = focusedTransactionId ?: return@LaunchedEffect
        val idx = displayedItems.indexOfFirst { it.id == targetId }
        if (idx >= 0) {
            // 6 fixed header items (+ optional drafts banner) precede items(displayedItems)
            val headerCount = 6 + if (pendingDraftCount > 0) 1 else 0
            listState.animateScrollToItem((headerCount + idx).coerceAtLeast(0))
            kotlinx.coroutines.delay(2600)
            onFocusedTransactionConsumed()
        }
    }

    if (showCustomDateRangeDialog) {
        CustomDateRangeDialog(
            initialStartEpochDay = dateFilter.customStartDateEpochDay,
            initialEndEpochDay = dateFilter.customEndDateEpochDay,
            onDismiss = { showCustomDateRangeDialog = false },
            onApply = { startEpochDay, endEpochDay ->
                onDateFilterChange(
                    TransactionDateFilter(
                        type = DateFilterType.CUSTOM_RANGE,
                        customStartDateEpochDay = startEpochDay,
                        customEndDateEpochDay = endEpochDay
                    )
                )
                showCustomDateRangeDialog = false
            }
        )
    }
    if (showAmountRangeDialog) {
        val minimum = minimumAmountText.trim().takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()
        val maximum = maximumAmountText.trim().takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()
        val minPaise = minimum?.let { parsePaise(minimumAmountText) }
        val maxPaise = maximum?.let { parsePaise(maximumAmountText) }
        val validMinimum = minimumAmountText.isBlank() || (minimum != null && minimum.signum() >= 0)
        val validMaximum = maximumAmountText.isBlank() || (maximum != null && maximum.signum() >= 0)
        val validRange = validMinimum && validMaximum && (minPaise == null || maxPaise == null || minPaise <= maxPaise)
        AlertDialog(
            onDismissRequest = { showAmountRangeDialog = false },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Amount Range", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = minimumAmountText,
                        onValueChange = { minimumAmountText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Minimum amount (₹)") },
                        shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        isError = !validMinimum
                    )
                    OutlinedTextField(
                        value = maximumAmountText,
                        onValueChange = { maximumAmountText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Maximum amount (₹)") },
                        shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        isError = !validMaximum
                    )
                    if (validMinimum && validMaximum && !validRange) {
                        Text("Minimum must not exceed maximum.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                    TextButton(
                        onClick = {
                            minimumAmountText = ""
                            maximumAmountText = ""
                            onAmountRangeChange(TransactionAmountRange())
                            showAmountRangeDialog = false
                        },
                        shapes = ButtonDefaults.shapes()
                    ) { Text("Clear") }
                    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                    TextButton(onClick = { showAmountRangeDialog = false }, shapes = ButtonDefaults.shapes()) { Text("Cancel") }
                    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                    Button(
                        onClick = {
                            onAmountRangeChange(TransactionAmountRange(minPaise, maxPaise))
                            showAmountRangeDialog = false
                        },
                        enabled = validRange,
                        shapes = ButtonDefaults.shapes()
                    ) { Text("Apply") }
                }
            },
            dismissButton = {}
        )
    }
    deletingLinkedTx?.let { (tx, linkedSettlement) ->
        @OptIn(ExperimentalMaterial3ExpressiveApi::class)
        AlertDialog(
            onDismissRequest = { deletingLinkedTx = null },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Delete Linked Transaction?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "Deleting \"${tx.description.ifBlank { "this transaction" }}\" (${money(tx.amountPaise)}) will also remove its linked Personal Ledger settlement for ${linkedSettlement.personName} and restore their owed balance.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptics.reject()
                        remove(tx.id)
                        deletingLinkedTx = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text("Delete Both")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { haptics.click(); deletingLinkedTx = null },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val effectiveBottomContentPadding = maxOf(bottomContentPadding - navBottomPadding, 120.dp)

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = effectiveBottomContentPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    coroutineScope.launch { listState.animateScrollToItem(0) }
                },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Spending",
                        style = MaterialTheme.typography.headlineMedium
                    )
                }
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
                        .size(44.dp)
                        .pressScale(settingsInteraction, targetScale = SpendTrackMotion.ScaleIcon)
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                }
            }
        }
        if (pendingDraftCount > 0) {
            item {
                PendingDraftsBanner(
                    pendingCount = pendingDraftCount,
                    onClick = onOpenDrafts
                )
            }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search transactions", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                trailingIcon = {
                    val reducedMotion = rememberReducedMotionEnabled()
                    AnimatedVisibility(
                        visible = query.isNotEmpty(),
                        enter = if (reducedMotion) {
                            fadeIn(tween(120, easing = SpendTrackMotion.EaseOut))
                        } else {
                            fadeIn(tween(120, easing = SpendTrackMotion.EaseOut)) +
                                scaleIn(initialScale = 0.92f, animationSpec = tween(120, easing = SpendTrackMotion.EaseOut))
                        },
                        exit = if (reducedMotion) {
                            fadeOut(tween(100, easing = SpendTrackMotion.EaseOut))
                        } else {
                            fadeOut(tween(100, easing = SpendTrackMotion.EaseOut)) +
                                scaleOut(targetScale = 0.92f, animationSpec = tween(100, easing = SpendTrackMotion.EaseOut))
                        }
                    ) {
                        IconButton(onClick = { haptics.click(); onQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent
                )
            )
        }
        item {
            SpendingAnalyticsCard(
                transactions = transactions,
                categories = categories,
                onApplyCategoryFilter = { catId ->
                    onCategoryFilterChange(if (categoryFilter == catId) null else catId)
                }
            )
        }
        item {
            val pillChipColors = FilterChipDefaults.filterChipColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                selectedTrailingIconColor = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f)) {
                    val catChipInteraction = remember { MutableInteractionSource() }
                    FilterChip(
                        selected = categoryFilter != null,
                        onClick = { haptics.selection(); categoryExpanded = true },
                        interactionSource = catChipInteraction,
                        shape = CircleShape,
                        colors = pillChipColors,
                        label = {
                            Text(
                                categories.find { it.id == categoryFilter }?.name ?: "All Categories",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        trailingIcon = {
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                        },
                        modifier = Modifier.fillMaxWidth().pressScale(catChipInteraction, SpendTrackMotion.ScaleButton)
                    )
                    DropdownMenu(
                        expanded = categoryExpanded,
                        onDismissRequest = { categoryExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("All categories") },
                            onClick = {
                                haptics.selection()
                                onCategoryFilterChange(null)
                                categoryExpanded = false
                            }
                        )
                        categories.filterNot { it.isIncomeCategory }.forEach { category ->
                            DropdownMenuItem(
                                text = { Text(category.name) },
                                onClick = {
                                    haptics.selection()
                                    onCategoryFilterChange(category.id)
                                    categoryExpanded = false
                                }
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    val dateChipInteraction = remember { MutableInteractionSource() }
                    FilterChip(
                        selected = dateFilter.type != DateFilterType.ALL_DATES,
                        onClick = { haptics.selection(); dateExpanded = true },
                        interactionSource = dateChipInteraction,
                        shape = CircleShape,
                        colors = pillChipColors,
                        label = {
                            Text(
                                dateFilter.label(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        trailingIcon = {
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                        },
                        modifier = Modifier.fillMaxWidth().pressScale(dateChipInteraction, SpendTrackMotion.ScaleButton)
                    )
                    DropdownMenu(
                        expanded = dateExpanded,
                        onDismissRequest = { dateExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("All dates") },
                            onClick = {
                                haptics.selection()
                                onDateFilterChange(TransactionDateFilter(DateFilterType.ALL_DATES))
                                dateExpanded = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("This month") },
                            onClick = {
                                haptics.selection()
                                onDateFilterChange(TransactionDateFilter(DateFilterType.THIS_MONTH))
                                dateExpanded = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Last 7 days") },
                            onClick = {
                                haptics.selection()
                                onDateFilterChange(TransactionDateFilter(DateFilterType.LAST_7_DAYS))
                                dateExpanded = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Last 30 days") },
                            onClick = {
                                haptics.selection()
                                onDateFilterChange(TransactionDateFilter(DateFilterType.LAST_30_DAYS))
                                dateExpanded = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Custom range…") },
                            onClick = {
                                haptics.selection()
                                dateExpanded = false
                                showCustomDateRangeDialog = true
                            }
                        )
                    }
                }
            }
        }
        item {
            val pillChipColors = FilterChipDefaults.filterChipColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                selectedTrailingIconColor = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    val accChipInteraction = remember { MutableInteractionSource() }
                    FilterChip(
                        selected = accountFilter != null,
                        onClick = { haptics.selection(); accountExpanded = true },
                        interactionSource = accChipInteraction,
                        shape = CircleShape,
                        colors = pillChipColors,
                        label = {
                            Text(
                                accountFilter?.let { id -> accounts.find { it.id == id }?.name }?.let { "Payment: $it" } ?: "Payment Method",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        trailingIcon = { Icon(Icons.Default.ArrowDropDown, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth().pressScale(accChipInteraction, SpendTrackMotion.ScaleButton)
                    )
                    DropdownMenu(expanded = accountExpanded, onDismissRequest = { accountExpanded = false }) {
                        DropdownMenuItem(
                        text = { Text("All Payment Methods") },
                            onClick = { haptics.selection(); onAccountFilterChange(null); accountExpanded = false }
                        )
                        accounts.forEach { account ->
                            DropdownMenuItem(
                                text = { Text(account.name) },
                                onClick = { haptics.selection(); onAccountFilterChange(account.id); accountExpanded = false }
                            )
                        }
                    }
                }
                val amountChipInteraction = remember { MutableInteractionSource() }
                FilterChip(
                    selected = amountRange.isActive,
                    onClick = { haptics.selection(); showAmountRangeDialog = true },
                    interactionSource = amountChipInteraction,
                    shape = CircleShape,
                    colors = pillChipColors,
                    label = {
                        Text(
                            amountRange.toLabel(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.weight(1f).pressScale(amountChipInteraction, SpendTrackMotion.ScaleButton)
                )
            }
        }
        item {
            ExpressiveConnectedButtonGroup(
                options = TransactionKindFilter.entries.toList(),
                selected = kindFilter,
                onSelect = onKindFilterChange,
                label = { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (visible.isEmpty()) {
            item {
                ExpressiveEmptyStateCard(
                    title = if (transactions.isEmpty()) "No Transactions Yet" else "No Matching Transactions",
                    message = if (transactions.isEmpty()) "Tap + to record your first transaction" else "Try adjusting your search or filters",
                    icon = Icons.Outlined.AccountBalanceWallet
                )
            }
        } else if (displayedItems.isEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExpressiveEmptyStateCard(
                        title = "No transactions in current week",
                        message = if (canQuickRevealPast) {
                            "${visible.size} matching transaction${if (visible.size == 1) "" else "s"} found in past weeks"
                        } else {
                            "Tap Load More below to load previous weeks"
                        },
                        icon = Icons.Outlined.AccountBalanceWallet
                    )
                    if (canQuickRevealPast) {
                        val revealInteraction = remember { MutableInteractionSource() }
                        @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                        Button(
                            onClick = {
                                haptics.selection()
                                loadAll = true
                            },
                            shapes = ButtonDefaults.shapes(),
                            interactionSource = revealInteraction,
                            modifier = Modifier
                                .fillMaxWidth()
                                .pressScale(revealInteraction)
                        ) {
                            Text("Show Past Transactions (${visible.size})")
                        }
                    }
                }
            }
        }
        items(displayedItems, key = { it.id }) { t ->
            val linkedSettlement = linkedSettlementByTxId[t.id]
            TransactionCard(
                transaction = t,
                accounts = accounts,
                categories = categories,
                accountMap = accountMap,
                categoryMap = categoryMap,
                onEdit = onEdit,
                onDelete = { txId ->
                    if (linkedSettlement != null) {
                        deletingLinkedTx = t to linkedSettlement
                    } else {
                        remove(txId)
                    }
                },
                isHighlighted = t.id == focusedTransactionId,
                linkedSettlementPersonName = linkedSettlement?.personName
            )
        }
        if (hasOlderTransactions && !canQuickRevealPast) {
            item {
                if (weeksBack >= 3) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val moreInteraction = remember { MutableInteractionSource() }
                        val allInteraction = remember { MutableInteractionSource() }
                        @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                        FilledTonalButton(
                            onClick = {
                                haptics.selection()
                                weeksBack++
                            },
                            shapes = ButtonDefaults.shapes(),
                            interactionSource = moreInteraction,
                            modifier = Modifier
                                .weight(1f)
                                .pressScale(moreInteraction)
                        ) {
                            Text("Load More")
                        }
                        @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                        Button(
                            onClick = {
                                haptics.selection()
                                loadAll = true
                            },
                            shapes = ButtonDefaults.shapes(),
                            interactionSource = allInteraction,
                            modifier = Modifier
                                .weight(1f)
                                .pressScale(allInteraction)
                        ) {
                            Text("Load All", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    val moreInteraction = remember { MutableInteractionSource() }
                    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                    FilledTonalButton(
                        onClick = {
                            haptics.selection()
                            weeksBack++
                        },
                        shapes = ButtonDefaults.shapes(),
                        interactionSource = moreInteraction,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                            .pressScale(moreInteraction)
                    ) {
                        Text("Load More")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TransactionCard(
    transaction: TransactionEntity,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    modifier: Modifier = Modifier,
    onEdit: ((TransactionEntity) -> Unit)? = null,
    onDelete: ((Long) -> Unit)? = null,
    accountMap: Map<Long, AccountEntity>? = null,
    categoryMap: Map<Long, CategoryEntity>? = null,
    isHighlighted: Boolean = false,
    linkedSettlementPersonName: String? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    val isTransfer = transaction.type == TransactionType.TRANSFER
    val isIncome = transaction.type == TransactionType.INCOME
    val dateText = formatDate(transaction.dateEpochDay)

    val cardInteractionSource = remember { MutableInteractionSource() }
    val cardModifier = if (onEdit != null) {
        modifier
            .fillMaxWidth()
            .pressScale(cardInteractionSource, targetScale = SpendTrackMotion.ScaleRow)
            .clickable(
                interactionSource = cardInteractionSource,
                indication = null,
                onClick = {
                    haptics.selection()
                    onEdit(transaction)
                }
            )
    } else {
        modifier.fillMaxWidth()
    }

    val badgeContainer = when {
        isTransfer -> MaterialTheme.colorScheme.secondaryContainer
        isIncome -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val badgeContent = when {
        isTransfer -> MaterialTheme.colorScheme.onSecondaryContainer
        isIncome -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val badgeIcon = when {
        isTransfer -> Icons.Rounded.SwapHoriz
        isIncome -> Icons.Default.ArrowDownward
        else -> Icons.Default.ArrowUpward
    }
    val badgeShape = when {
        isTransfer -> MaterialShapes.Circle
        isIncome -> MaterialShapes.Cookie9Sided
        else -> MaterialShapes.Clover4Leaf
    }

    val cardContainer by animateColorAsState(
        targetValue = if (isHighlighted) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = tween(SpendTrackMotion.DurationNormal, easing = SpendTrackMotion.EaseOut),
        label = "TxHighlightContainer"
    )
    Card(
        modifier = cardModifier,
        shape = MaterialTheme.shapes.extraLarge,
        border = if (isHighlighted) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        colors = CardDefaults.cardColors(containerColor = cardContainer)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 14.dp,
                    top = 14.dp,
                    end = if (onEdit != null || onDelete != null) 8.dp else 16.dp,
                    bottom = 14.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ExpressiveTonalIconBadge(
                icon = badgeIcon,
                contentDescription = null,
                containerColor = badgeContainer,
                contentColor = badgeContent,
                polygon = badgeShape,
                size = 40.dp,
                iconSize = 18.dp
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = if (onEdit != null || onDelete != null) 4.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Primary line: description/type yields space first, amount gets guaranteed width
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val title = if (isTransfer && transaction.description.isNotBlank()) {
                        transaction.description
                    } else if (isTransfer) {
                        "Transfer"
                    } else {
                        transaction.description.ifBlank { "Transaction" }
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(end = 10.dp)
                    )
                    val absPaise = Math.abs(transaction.amountPaise)
                    val amountText = when {
                        isTransfer -> money(absPaise)
                        isIncome -> "+${money(absPaise)}"
                        else -> "−${money(absPaise)}"
                    }
                    val amountColor = when {
                        isTransfer -> MaterialTheme.colorScheme.secondary
                        isIncome -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    Text(
                        text = amountText,
                        style = MaterialTheme.typography.titleMedium.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = amountColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                // Secondary line: transfer route or category/account/date
                if (isTransfer) {
                    val src = accountMap?.get(transaction.accountId)?.name
                        ?: accounts.find { it.id == transaction.accountId }?.name ?: "Account"
                    val dst = (transaction.destinationAccountId?.let { accountMap?.get(it)?.name })
                        ?: accounts.find { it.id == transaction.destinationAccountId }?.name ?: "Account"
                    Text(
                        text = "$src → $dst",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metadata = if (transaction.description.isNotBlank()) "$dateText · ${transaction.description}" else dateText
                    Text(
                        text = metadata,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    val cat = categoryMap?.get(transaction.categoryId)?.name
                        ?: categories.find { it.id == transaction.categoryId }?.name ?: "Other"
                    val acc = accountMap?.get(transaction.accountId)?.name
                        ?: accounts.find { it.id == transaction.accountId }?.name ?: "Account"
                    Text(
                        text = "$cat · $acc · $dateText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!transaction.sharedWith.isNullOrBlank()) {
                    Text(
                        text = "Shared with: ${transaction.sharedWith}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!linkedSettlementPersonName.isNullOrBlank()) {
                    Text(
                        text = "Linked settlement · $linkedSettlementPersonName",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (onEdit != null || onDelete != null) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (onEdit != null) {
                        val editInteractionSource = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = { haptics.click(); onEdit(transaction) },
                            shapes = IconButtonDefaults.shapes(),
                            interactionSource = editInteractionSource,
                            modifier = Modifier
                                .size(40.dp)
                                .pressScale(editInteractionSource, targetScale = SpendTrackMotion.ScaleIcon)
                        ) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "Edit Transaction",
                                tint = LocalContentColor.current,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (onDelete != null) {
                        val deleteInteractionSource = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = { haptics.reject(); onDelete(transaction.id) },
                            shapes = IconButtonDefaults.shapes(),
                            interactionSource = deleteInteractionSource,
                            modifier = Modifier
                                .size(40.dp)
                                .pressScale(deleteInteractionSource, targetScale = SpendTrackMotion.ScaleIcon)
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Delete Transaction",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun LoansOwed(
    loans: List<LoanEntity>,
    owed: List<OwedEntity>,
    settlementAllocations: List<com.spendtrack.app.data.local.SettlementAllocationEntity> = emptyList(),
    accounts: List<AccountEntity> = emptyList(),
    transactions: List<TransactionEntity> = emptyList(),
    bottomContentPadding: Dp,
    listState: LazyListState = rememberLazyListState(),
    onUpdateLoan: (LoanEntity) -> Unit,
    onDeleteLoan: (LoanEntity) -> Unit,
    onRepayLoan: (Long, Long, Long) -> Unit,
    onOpenPersonLedger: (String) -> Unit,
    onSquareOffPerson: (String) -> Unit,
    onSettings: () -> Unit,
    onModalVisibilityChange: (Boolean) -> Unit = {}
) {
    val haptics = rememberSpendTrackHaptics()
    val coroutineScope = rememberCoroutineScope()
    val personSummaries = remember(owed, settlementAllocations) {
        PersonalLedgerCalculator.consolidateByPerson(owed, settlementAllocations)
    }
    val visiblePersonSummaries = remember(personSummaries) { PersonalLedgerCalculator.filterActive(personSummaries) }
    val (owedToMe, iOwe) = remember(personSummaries) { PersonalLedgerCalculator.calculateTotals(personSummaries) }
    var managingLoan by remember { mutableStateOf<LoanEntity?>(null) }
    var historyLoan by remember { mutableStateOf<LoanEntity?>(null) }
    var squaringOffSummary by remember { mutableStateOf<PersonLedgerSummary?>(null) }
    val hasModalOpen = managingLoan != null || historyLoan != null || squaringOffSummary != null
    LaunchedEffect(hasModalOpen) {
        onModalVisibilityChange(hasModalOpen)
    }
    DisposableEffect(Unit) {
        onDispose { onModalVisibilityChange(false) }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    coroutineScope.launch { listState.animateScrollToItem(0) }
                },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Ledger",
                        style = MaterialTheme.typography.headlineMedium
                    )
                }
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
                        .size(44.dp)
                        .pressScale(settingsInteraction)
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                }
            }
        }
        item { Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) { SmallMetric("Owed to you", money(owedToMe), Modifier.weight(1f).fillMaxHeight()); SmallMetric("You owe", money(iOwe), Modifier.weight(1f).fillMaxHeight()) } }
        item {
            ExpressiveSectionTitle(
                title = "Loans",
                badgeText = if (loans.isNotEmpty()) "${loans.size}" else null
            )
        }
        if (loans.isEmpty()) item {
            ExpressiveEmptyStateCard(
                title = "No loans tracked yet",
                message = "Tap + to add a loan.",
                icon = Icons.Rounded.AccountBalance
            )
        }
        items(loans, key = { "loan_${it.id}" }) { loan ->
            LoanCard(
                loan = loan,
                onShowHistory = { historyLoan = loan },
                onManage = { haptics.click(); managingLoan = loan }
            )
        }
        item {
            ExpressiveSectionTitle(
                title = "Personal Ledger",
                badgeText = if (visiblePersonSummaries.isNotEmpty()) "${visiblePersonSummaries.size}" else null
            )
        }
        if (visiblePersonSummaries.isEmpty()) item {
            ExpressiveEmptyStateCard(
                title = "No Personal Ledger Entries",
                message = "Tap + to log money owed to you or by you.",
                icon = Icons.Outlined.People
            )
        }
        items(visiblePersonSummaries, key = { "person_${it.normalizedName}" }) { summary ->
            val statusLabel = when {
                summary.canSquareOff -> "Matched · ${money(summary.pendingOwedToMePaise)} each"
                summary.netDirection == OwedDirection.OWED_TO_ME -> "Owes you"
                summary.netDirection == OwedDirection.I_OWE -> "You owe"
                else -> "Settled"
            }
            val countLabel = if (!summary.canSquareOff && summary.entries.size > 1) {
                "$statusLabel · ${summary.entries.size} entries"
            } else {
                statusLabel
            }
            PersonLedgerSummaryCard(
                summary = summary,
                statusText = countLabel,
                onClick = { haptics.click(); onOpenPersonLedger(summary.normalizedName) },
                onSquareOffClick = if (summary.canSquareOff) {
                    { haptics.click(); squaringOffSummary = summary }
                } else {
                    null
                }
            )
        }
    }
    historyLoan?.let { selectedLoan ->
        val repayments = remember(transactions, selectedLoan.id, selectedLoan.name) {
            com.spendtrack.app.ui.ledger.LoanRepaymentHistoryCalculator.repaymentsForLoan(selectedLoan, transactions)
        }
        LoanHistoryDialog(
            loan = selectedLoan,
            repayments = repayments,
            accounts = accounts,
            onDismiss = { historyLoan = null },
            onManageLoan = {
                historyLoan = null
                managingLoan = selectedLoan
            }
        )
    }
    managingLoan?.let { loan ->
        LoanManageDialog(
            loan = loan,
            accounts = accounts,
            onDismiss = { managingLoan = null },
            onSave = { haptics.confirm(); onUpdateLoan(it); managingLoan = null },
            onDelete = { haptics.reject(); onDeleteLoan(loan); managingLoan = null },
            onRepay = { accountId, amount ->
                haptics.confirm()
                onRepayLoan(loan.id, accountId, amount)
                managingLoan = null
            }
        )
    }
    squaringOffSummary?.let { target ->
        SquareOffConfirmDialog(
            displayName = target.displayName,
            amountPaise = target.pendingOwedToMePaise,
            onDismiss = { squaringOffSummary = null },
            onConfirm = {
                haptics.confirm()
                onSquareOffPerson(target.normalizedName)
                squaringOffSummary = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PersonLedgerSummaryCard(
    summary: PersonLedgerSummary,
    statusText: String,
    onClick: () -> Unit,
    onSquareOffClick: (() -> Unit)? = null
) {
    val cardInteraction = remember { MutableInteractionSource() }
    val statusColor = when {
        summary.canSquareOff -> MaterialTheme.colorScheme.tertiary
        summary.netDirection == OwedDirection.OWED_TO_ME -> MaterialTheme.colorScheme.primary
        summary.netDirection == OwedDirection.I_OWE -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val pillContainer = when {
        summary.canSquareOff -> MaterialTheme.colorScheme.tertiaryContainer
        summary.netDirection == OwedDirection.OWED_TO_ME -> MaterialTheme.colorScheme.primaryContainer
        summary.netDirection == OwedDirection.I_OWE -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val pillContent = when {
        summary.canSquareOff -> MaterialTheme.colorScheme.onTertiaryContainer
        summary.netDirection == OwedDirection.OWED_TO_ME -> MaterialTheme.colorScheme.onPrimaryContainer
        summary.netDirection == OwedDirection.I_OWE -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(cardInteraction, targetScale = 0.985f)
            .clickable(interactionSource = cardInteraction, indication = null, onClick = onClick),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    summary.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    money(summary.netAmountPaise),
                    style = MaterialTheme.typography.titleLarge.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = statusColor
                )
                Surface(shape = RoundedCornerShape(100), color = pillContainer) {
                    Text(
                        statusText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = pillContent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            if (onSquareOffClick != null) {
                FilledTonalButton(
                    onClick = onSquareOffClick,
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Square Off", maxLines = 1, softWrap = false)
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "View details",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PersonLedgerDetailScreen(
    summary: PersonLedgerSummary,
    personId: Long?,
    owedEntries: List<OwedEntity>,
    settlementAllocations: List<com.spendtrack.app.data.local.SettlementAllocationEntity> = emptyList(),
    transactions: List<TransactionEntity>,
    accounts: List<AccountEntity>,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onUpdateOwed: (OwedEntity) -> Unit,
    onDeleteOwed: (OwedEntity) -> Unit,
    onSettleOwed: (Long, Long, Long) -> Unit,
    onSettlePersonNet: (String, Long, Long) -> Unit,
    onLinkExistingTransaction: (Long, Long) -> Unit,
    onUnlinkSettlement: (Long) -> Unit,
    onSquareOffPerson: (String) -> Unit,
    onNavigateToOriginalTransaction: (Long) -> Unit
) {
    val haptics = rememberSpendTrackHaptics()
    val txMap = remember(transactions) { transactions.associateBy { it.id } }
    val accountMap = remember(accounts) { accounts.associateBy { it.id } }
    val linkedTransactionIds = remember(owedEntries, settlementAllocations) {
        val ids = owedEntries.mapNotNullTo(HashSet()) { it.linkedTransactionId }
        settlementAllocations.forEach { ids += it.settlementTransactionId }
        ids
    }
    val allocationsByOwedId = remember(settlementAllocations) {
        settlementAllocations.groupBy { it.owedId }
    }
    var managingOwed by remember { mutableStateOf<OwedEntity?>(null) }
    var settlingOwed by remember { mutableStateOf<OwedEntity?>(null) }
    var settlingNet by remember { mutableStateOf(false) }
    var confirmingSquareOff by remember { mutableStateOf(false) }

    val netTitle = when {
        summary.canSquareOff -> "Ready to Square Off"
        summary.netDirection == OwedDirection.OWED_TO_ME -> "Net Owes You"
        summary.netDirection == OwedDirection.I_OWE -> "Net You Owe"
        else -> "All Settled"
    }
    val heroContainer = when {
        summary.canSquareOff -> MaterialTheme.colorScheme.tertiaryContainer
        summary.netDirection == OwedDirection.OWED_TO_ME -> MaterialTheme.colorScheme.primaryContainer
        summary.netDirection == OwedDirection.I_OWE -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val heroContent = when {
        summary.canSquareOff -> MaterialTheme.colorScheme.onTertiaryContainer
        summary.netDirection == OwedDirection.OWED_TO_ME -> MaterialTheme.colorScheme.onPrimaryContainer
        summary.netDirection == OwedDirection.I_OWE -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding + 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = summary.displayName,
                subtitle = "Personal Ledger",
                onBack = onBack
            )
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraExtraLarge,
                colors = CardDefaults.cardColors(containerColor = heroContainer)
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(netTitle, style = MaterialTheme.typography.titleMedium, color = heroContent)
                    Text(
                        money(summary.netAmountPaise),
                        style = MaterialTheme.typography.headlineMedium.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = heroContent
                    )
                    Text(
                        if (summary.canSquareOff) {
                            "Equal pending balances (${money(summary.pendingOwedToMePaise)} each way) · ${summary.pendingEntryCount} pending · ${summary.settledEntryCount} settled"
                        } else {
                            "${summary.pendingEntryCount} pending · ${summary.settledEntryCount} settled"
                        },
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = heroContent.copy(alpha = 0.85f)
                    )
                    if (summary.canSquareOff) {
                        Button(
                            onClick = { haptics.click(); confirmingSquareOff = true },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Square Off Balances")
                        }
                    } else if (summary.netAmountPaise > 0L) {
                        Button(
                            onClick = { haptics.click(); settlingNet = true },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Settle Up (${money(summary.netAmountPaise)})")
                        }
                    }
                }
            }
        }
        item {
            ExpressiveSectionTitle(
                title = "Settlement Records",
                badgeText = "${summary.entries.size}"
            )
        }
        items(summary.entries, key = { "detail_owed_${it.id}" }) { entry ->
            val isLinkedSettlement = entry.isSettlement || entry.linkedTransactionId != null
            if (isLinkedSettlement) {
                val linkedTx = entry.linkedTransactionId?.let { txMap[it] }
                val linkedAcc = linkedTx?.let { accountMap[it.accountId] }
                val isIncoming = entry.direction == OwedDirection.OWED_TO_ME
                val dateEpoch = entry.dateEpochDay ?: linkedTx?.dateEpochDay
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(100),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = if (isIncoming) "Linked Settlement · Received" else "Linked Settlement · Paid",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                Text(
                                    text = linkedTx?.description?.ifBlank { entry.note } ?: entry.note.ifBlank { "Linked settlement" },
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = money(entry.amountPaise),
                                style = MaterialTheme.typography.titleMedium.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        val metaParts = listOfNotNull(
                            linkedAcc?.name,
                            dateEpoch?.let { formatDdMmmYyyy(it) }
                        )
                        if (metaParts.isNotEmpty()) {
                            Text(
                                text = metaParts.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (linkedTx != null) {
                                FilledTonalButton(
                                    onClick = {
                                        haptics.click()
                                        onNavigateToOriginalTransaction(linkedTx.id)
                                    },
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("View Transaction", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.width(4.dp))
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                            }
                            entry.linkedTransactionId?.let { txId ->
                                OutlinedButton(
                                    onClick = {
                                        haptics.selection()
                                        onUnlinkSettlement(txId)
                                    },
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = if (linkedTx == null) Modifier.weight(1f) else Modifier
                                ) {
                                    Icon(Icons.Outlined.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Unlink")
                                }
                            }
                        }
                    }
                }
            } else {
                val originTx = entry.sourceTransactionId?.let { txMap[it] }
                val isIncoming = entry.direction == OwedDirection.OWED_TO_ME
                val isSettled = entry.amountPaise <= 0L
                val badgeBg = when {
                    isSettled -> MaterialTheme.colorScheme.surfaceContainerHighest
                    isIncoming -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.errorContainer
                }
                val badgeFg = when {
                    isSettled -> MaterialTheme.colorScheme.onSurfaceVariant
                    isIncoming -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onErrorContainer
                }
                val badgeText = when {
                    isSettled -> "Settled"
                    isIncoming -> "Owes you"
                    else -> "You owe"
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Surface(shape = RoundedCornerShape(100), color = badgeBg) {
                                    Text(
                                        badgeText,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = badgeFg,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                Text(
                                    entry.note.ifBlank { originTx?.description?.ifBlank { "Shared entry" } ?: "Ledger entry" },
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                money(entry.amountPaise),
                                style = MaterialTheme.typography.titleMedium.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = if (isSettled) MaterialTheme.colorScheme.onSurfaceVariant else badgeFg
                            )
                        }
                        if (entry.originalAmountPaise > 0L || entry.repaidAmountPaise > 0L) {
                            val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise
                            Text(
                                "Original: ${money(orig)} · Settled: ${money(entry.repaidAmountPaise)}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (originTx != null) {
                            Text(
                                "Source tx: ${originTx.description.ifBlank { "Transaction" }} · ${formatDate(originTx.dateEpochDay)} · ${money(originTx.amountPaise)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else if (entry.sourceTransactionId != null) {
                            Text(
                                "Original transaction was deleted",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val entryAllocations = allocationsByOwedId[entry.id].orEmpty()
                        entryAllocations.forEach { alloc ->
                            val allocTx = txMap[alloc.settlementTransactionId]
                            val allocLabel = allocTx?.description?.ifBlank { "Linked transaction" } ?: "Linked settlement"
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = "Linked: $allocLabel",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${formatDdMmmYyyy(alloc.dateEpochDay)} · Applied ${money(alloc.appliedPaise)}",
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (allocTx != null) {
                                            TextButton(
                                                onClick = { haptics.click(); onNavigateToOriginalTransaction(allocTx.id) },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                            ) { Text("View") }
                                        }
                                        TextButton(
                                            onClick = { haptics.selection(); onUnlinkSettlement(alloc.settlementTransactionId) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) { Text("Unlink") }
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (originTx != null) {
                                FilledTonalButton(
                                    onClick = {
                                        haptics.click()
                                        onNavigateToOriginalTransaction(originTx.id)
                                    },
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("View Original", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.width(4.dp))
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                            }
                            if (!isSettled) {
                                OutlinedButton(
                                    onClick = { haptics.click(); settlingOwed = entry },
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = if (originTx == null) Modifier.weight(1f) else Modifier
                                ) {
                                    Text("Settle")
                                }
                            }
                            ActionIcon(Icons.Default.Edit, "Manage entry") {
                                haptics.click()
                                managingOwed = entry
                            }
                        }
                    }
                }
            }
        }
    }

    managingOwed?.let { entry ->
        OwedManageDialog(
            owed = entry,
            onDismiss = { managingOwed = null },
            onSave = { haptics.confirm(); onUpdateOwed(it); managingOwed = null },
            onDelete = { haptics.reject(); onDeleteOwed(entry); managingOwed = null },
            onOpenSettle = {
                val target = entry
                managingOwed = null
                settlingOwed = target
            }
        )
    }
    settlingOwed?.let { entry ->
        val resolvedPersonId = personId
        val canLinkForSingleEntry = resolvedPersonId != null && summary.netDirection == entry.direction && summary.netAmountPaise > 0L
        SettleOwedDialog(
            owed = entry,
            accounts = accounts,
            personSummary = if (canLinkForSingleEntry) summary else null,
            transactions = transactions,
            linkedTransactionIds = linkedTransactionIds,
            onDismiss = { settlingOwed = null },
            onSettle = { amount, accountId ->
                haptics.confirm()
                onSettleOwed(entry.id, amount, accountId)
                settlingOwed = null
            },
            onLinkExisting = if (resolvedPersonId != null && summary.netDirection == entry.direction && summary.netAmountPaise > 0L) {
                { txId ->
                    haptics.confirm()
                    onLinkExistingTransaction(txId, resolvedPersonId)
                    settlingOwed = null
                }
            } else null
        )
    }
    if (settlingNet && summary.netDirection != null && summary.netAmountPaise > 0L) {
        SettleBalanceBottomSheet(
            title = "Settle Up with ${summary.displayName}",
            subtitle = if (summary.netDirection == OwedDirection.OWED_TO_ME) {
                "Receive settlement from ${summary.displayName}"
            } else {
                "Pay settlement to ${summary.displayName}"
            },
            maxAmountPaise = summary.netAmountPaise,
            isIncoming = summary.netDirection == OwedDirection.OWED_TO_ME,
            accounts = accounts,
            itemKey = "net_${summary.normalizedName}",
            personSummary = summary,
            transactions = transactions,
            linkedTransactionIds = linkedTransactionIds,
            onDismiss = { settlingNet = false },
            onSettle = { amount, accountId ->
                haptics.confirm()
                onSettlePersonNet(summary.normalizedName, amount, accountId)
                settlingNet = false
            },
            onLinkExisting = personId?.let { targetPersonId ->
                { txId ->
                    haptics.confirm()
                    onLinkExistingTransaction(txId, targetPersonId)
                    settlingNet = false
                }
            }
        )
    }
    if (confirmingSquareOff && summary.canSquareOff) {
        SquareOffConfirmDialog(
            displayName = summary.displayName,
            amountPaise = summary.pendingOwedToMePaise,
            onDismiss = { confirmingSquareOff = false },
            onConfirm = {
                haptics.confirm()
                onSquareOffPerson(summary.normalizedName)
                confirmingSquareOff = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SquareOffConfirmDialog(
    displayName: String,
    amountPaise: Long,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Square off with $displayName?") },
        text = {
            Text(
                "You owe ${money(amountPaise)} and $displayName owes you ${money(amountPaise)}. " +
                    "Squaring off will mark all pending entries for $displayName as settled with no bank transaction or balance change."
            )
        },
        confirmButton = {
            Button(onClick = onConfirm, shapes = ButtonDefaults.shapes()) {
                Text("Square Off")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun SharedExpensesPeopleScreen(
    people: List<PersonEntity>,
    transactions: List<TransactionEntity>,
    recurringTransactions: List<RecurringTransactionEntity>,
    owed: List<OwedEntity>,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onCreate: (String) -> Unit,
    onRename: (Long, String) -> Unit,
    onSetActive: (Long, Boolean) -> Unit,
    onDelete: (Long) -> Unit
) {
    val haptics = rememberSpendTrackHaptics()
    var name by remember { mutableStateOf("") }
    var managing by remember { mutableStateOf<PersonEntity?>(null) }
    var editing by remember { mutableStateOf<PersonEntity?>(null) }
    var deleting by remember { mutableStateOf<PersonEntity?>(null) }
    val dialogPerson = editing ?: deleting

    // Precompute split metadata once instead of parsing JSON inside every visible list item
    val splitStats = remember(transactions, owed, recurringTransactions) {
        val countsByKey = HashMap<String, Int>()
        val historyKeys = HashSet<String>()
        transactions.forEach { tx ->
            val participantKeys = HashSet<String>()
            val split = SharedExpenseHelper.deserialize(tx.splitDetails)
            split?.participants.orEmpty().forEach { n ->
                n.trim().takeIf(String::isNotBlank)?.let { participantKeys.add(it.lowercase(Locale.ROOT)) }
            }
            split?.shares?.keys.orEmpty().forEach { n ->
                n.trim().takeIf(String::isNotBlank)?.let { historyKeys.add(it.lowercase(Locale.ROOT)) }
            }
            tx.sharedWith.split(",").forEach { n ->
                n.trim().takeIf(String::isNotBlank)?.let { participantKeys.add(it.lowercase(Locale.ROOT)) }
            }
            participantKeys.forEach { key ->
                historyKeys.add(key)
                countsByKey[key] = (countsByKey[key] ?: 0) + 1
            }
        }
        val balanceByKey = HashMap<String, Long>()
        owed.forEach { entry ->
            val key = entry.personName.trim().lowercase(Locale.ROOT)
            if (key.isNotBlank()) {
                historyKeys.add(key)
                val delta = if (entry.direction == OwedDirection.OWED_TO_ME) entry.amountPaise else -entry.amountPaise
                balanceByKey[key] = (balanceByKey[key] ?: 0L) + delta
            }
        }
        recurringTransactions.forEach { rt ->
            rt.sharedWith.split(",").forEach { n ->
                n.trim().takeIf(String::isNotBlank)?.let { historyKeys.add(it.lowercase(Locale.ROOT)) }
            }
        }
        Triple(countsByKey, balanceByKey, historyKeys)
    }
    val txCountByPerson = splitStats.first
    val balanceByPerson = splitStats.second
    val historyPeopleKeys = splitStats.third

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Shared Expenses",
                subtitle = "Manage participants & settlements",
                onBack = onBack
            )
        }
        item {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Add person", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                shape = RoundedCornerShape(28.dp),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent
                ),
                trailingIcon = {
                    FilledTonalIconButton(
                        onClick = { if (name.isNotBlank()) { haptics.confirm(); onCreate(name.trim()); name = "" } },
                        enabled = name.isNotBlank(),
                        shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.padding(end = 4.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add person")
                    }
                }
            )
        }
        if (people.isEmpty()) item {
            ExpressiveEmptyStateCard(
                title = "No participants yet",
                message = "People you add here will be available in shared expense participants.",
                icon = Icons.Outlined.People
            )
        }
        items(people, key = { it.id }) { person ->
            val personKey = person.name.trim().lowercase(Locale.ROOT)
            val relatedCount = txCountByPerson[personKey] ?: 0
            val balance = balanceByPerson[personKey] ?: 0L
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = MaterialTheme.shapes.extraLarge
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ExpressiveTonalIconBadge(
                            icon = Icons.Outlined.People,
                            contentDescription = null,
                            containerColor = if (person.isActive) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (person.isActive) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            polygon = MaterialShapes.Clover4Leaf,
                            size = 42.dp,
                            iconSize = 20.dp
                        )
                        Column(Modifier.weight(1f)) {
                            Text(person.name, style = MaterialTheme.typography.titleMedium)
                            Text("$relatedCount shared expenses${if (!person.isActive) " · Inactive" else ""}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                        FilledTonalButton(
                            onClick = { haptics.click(); managing = person },
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) { Text("Edit") }
                    }
                    if (balance != 0L) {
                        Surface(
                            shape = RoundedCornerShape(100),
                            color = if (balance > 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                "${if (balance > 0) "Owed to you" else "You owe"}: ${money(kotlin.math.abs(balance))}",
                                style = MaterialTheme.typography.labelLarge.tabular(),
                                color = if (balance > 0) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }
    }
    managing?.let { person ->
        val hasHistory = person.name.trim().lowercase(Locale.ROOT) in historyPeopleKeys
        AlertDialog(
            onDismissRequest = { managing = null },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(person.name, style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { editing = person; managing = null },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Rename") }
                    FilledTonalButton(
                        onClick = { haptics.selection(); onSetActive(person.id, !person.isActive); managing = null },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (person.isActive) "Disable" else "Enable")
                    }
                    if (hasHistory) Text("Delete unavailable because this person has financial history.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    else OutlinedButton(
                        onClick = { deleting = person; managing = null },
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Delete") }
                }
            },
            confirmButton = { TextButton(onClick = { managing = null }, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
        )
    }
    if (dialogPerson != null) {
        val isRename = editing != null
        var renameName by remember(dialogPerson.id, isRename) { mutableStateOf(dialogPerson.name) }
        AlertDialog(
            onDismissRequest = { editing = null; deleting = null },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(if (isRename) "Rename person" else "Delete person?", style = MaterialTheme.typography.titleLarge) },
            text = {
                if (isRename) {
                    val duplicate = people.any { it.id != dialogPerson.id && it.name.trim().equals(renameName.trim(), ignoreCase = true) }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = renameName, onValueChange = { renameName = it }, label = { Text("Name") }, shape = MaterialTheme.shapes.medium, singleLine = true)
                        if (duplicate) Text("A person with this name already exists.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                else Text("This person has no historical shared expenses or Ledger records and will be removed.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isRename && renameName.isNotBlank()) onRename(dialogPerson.id, renameName.trim())
                        else if (!isRename) onDelete(dialogPerson.id)
                        editing = null; deleting = null
                    },
                    enabled = !isRename || (renameName.isNotBlank() && people.none { it.id != dialogPerson.id && it.name.trim().equals(renameName.trim(), ignoreCase = true) }),
                    shapes = ButtonDefaults.shapes()
                ) { Text(if (isRename) "Save" else "Delete") }
            },
            dismissButton = { TextButton(onClick = { editing = null; deleting = null }, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
        )
    }
}

private fun settingsSegmentShape(index: Int, count: Int): RoundedCornerShape = expressiveSegmentShape(index, count)

@Composable
private fun SettingsCountPill(text: String) = ExpressiveCountBadge(text)

@Composable
private fun SettingsSectionHeader(text: String) = ExpressiveSettingsSectionHeader(text)

@Composable
private fun SettingsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) = ExpressiveSettingsGroupCard(modifier = modifier, content = content)

@Composable
private fun SettingsRow(
    title: String,
    sub: String = "",
    icon: ImageVector? = null,
    iconContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    iconTintColor: Color = MaterialTheme.colorScheme.primary,
    shape: RoundedCornerShape = RoundedCornerShape(20.dp),
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    trailing: @Composable (() -> Unit)? = null,
    onClick: () -> Unit = {}
) = ExpressiveSettingsRow(
    title = title,
    sub = sub,
    icon = icon,
    iconContainerColor = iconContainerColor,
    iconTintColor = iconTintColor,
    shape = shape,
    containerColor = containerColor,
    trailing = trailing,
    onClick = onClick
)

private enum class SettingsFilterChip(val label: String) {
    ALL("All"),
    MONEY("Money"),
    PREFERENCES("Preferences"),
    DATA("Data"),
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsSculptedHeroTile(
    title: String,
    subtitle: String,
    count: Int,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    subtitleColor: Color,
    iconContainerColor: Color,
    iconTintColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberSpendTrackHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val tileShape = RoundedCornerShape(24.dp)
    Surface(
        modifier = modifier
            .pressScale(interactionSource, targetScale = 0.98f)
            .clip(tileShape)
            .clickable(interactionSource = interactionSource, indication = null) {
                haptics.click()
                onClick()
            },
        shape = tileShape,
        color = containerColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(iconContainerColor, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTintColor,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp, lineHeight = 36.sp).tabular(),
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
            }
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsFixedDepositBanner(
    activeFdCount: Int,
    onClick: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val bannerShape = RoundedCornerShape(24.dp)
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleRow)
            .clip(bannerShape)
            .clickable(interactionSource = interactionSource, indication = null) {
                haptics.click()
                onClick()
            },
        shape = bannerShape,
        color = colors.tertiaryContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(colors.onTertiaryContainer.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Savings,
                    contentDescription = null,
                    tint = colors.onTertiaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Fixed Deposits",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onTertiaryContainer
                )
                Text(
                    text = "Track maturity & interest yield",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onTertiaryContainer.copy(alpha = 0.8f)
                )
            }
            Surface(
                shape = CircleShape,
                color = colors.onTertiaryContainer.copy(alpha = 0.14f)
            ) {
                Text(
                    text = "$activeFdCount",
                    style = MaterialTheme.typography.labelLarge.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = colors.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsUtilityTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconContainerColor: Color,
    iconTintColor: Color,
    badgeText: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberSpendTrackHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val utilityShape = RoundedCornerShape(22.dp)
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .pressScale(interactionSource, targetScale = 0.98f)
            .clip(utilityShape)
            .clickable(interactionSource = interactionSource, indication = null) {
                haptics.click()
                onClick()
            },
        shape = utilityShape,
        color = colors.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .background(iconContainerColor, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTintColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (badgeText != null) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceContainerHigh
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            maxLines = 1
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun Settings(
    accounts: Int,
    categories: Int,
    activeFdCount: Int,
    activeRecurringCount: Int,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onAccounts: () -> Unit,
    onCategories: () -> Unit,
    onFixedDeposits: () -> Unit,
    onRecurring: () -> Unit,
    onBudgets: () -> Unit,
    onData: () -> Unit,
    onDataHealthAudit: () -> Unit = onData,
    onImportStatement: () -> Unit = onData,
    onReminders: () -> Unit,
    onAppearance: () -> Unit,
    onAbout: () -> Unit,
    onSharedExpenses: () -> Unit,
    biometricEnabled: Boolean,
    onBiometricPreferenceChange: (Boolean) -> Unit,
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    trueBlack: Boolean = false,
    pendingDraftCount: Int = 0,
    onNotificationAutoDraft: () -> Unit = {}
) {
    val haptics = rememberSpendTrackHaptics()
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var hasNotificationAccess by remember {
        mutableStateOf(NotificationAutoDraftPreferences.isNotificationAccessGranted(context))
    }
    var autoDraftEnabled by remember {
        mutableStateOf(NotificationAutoDraftPreferences.isAutoDraftEnabled(context))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                hasNotificationAccess = NotificationAutoDraftPreferences.isNotificationAccessGranted(context)
                autoDraftEnabled = NotificationAutoDraftPreferences.isAutoDraftEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val appVersion = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
            .getOrDefault("")
    }
    var searchQuery by remember { mutableStateOf("") }
    var selectedChip by rememberSaveable { mutableStateOf(SettingsFilterChip.ALL) }

    data class MoneyUtilitySpec(
        val title: String,
        val sub: String,
        val icon: ImageVector,
        val iconContainerColor: Color,
        val iconTintColor: Color,
        val badgeText: String? = null,
        val onClick: () -> Unit,
    )

    data class PreferenceSpec(
        val title: String,
        val sub: String,
        val icon: ImageVector,
        val iconContainerColor: Color,
        val iconTintColor: Color,
        val trailing: (@Composable () -> Unit)? = null,
        val onClick: () -> Unit,
    )

    val colors = MaterialTheme.colorScheme
    val query = searchQuery.trim().lowercase()
    val effectiveChip = if (query.isNotEmpty()) SettingsFilterChip.ALL else selectedChip

    fun matches(title: String, sub: String): Boolean {
        if (query.isEmpty()) return true
        return title.lowercase().contains(query) || sub.lowercase().contains(query)
    }

    val showAccountsHero = matches("Accounts", "Bank accounts, wallets & cards")
    val showCategoriesHero = matches("Categories", "Expense & income labels")
    val showFdBanner = matches("Fixed Deposits", "Track maturity & interest yield")

    val utilityItems = listOf(
        MoneyUtilitySpec(
            title = "Shared Expenses",
            sub = "Participants for splits",
            icon = Icons.Outlined.People,
            iconContainerColor = colors.tertiaryContainer,
            iconTintColor = colors.onTertiaryContainer,
            onClick = { haptics.click(); onSharedExpenses() }
        ),
        MoneyUtilitySpec(
            title = "Budget",
            sub = "Monthly spending limits",
            icon = Icons.Outlined.PieChart,
            iconContainerColor = colors.secondaryContainer,
            iconTintColor = colors.onSecondaryContainer,
            onClick = { haptics.click(); onBudgets() }
        ),
        MoneyUtilitySpec(
            title = "Recurring Transactions",
            sub = "Schedules & EMIs",
            icon = Icons.Outlined.Repeat,
            iconContainerColor = colors.primaryContainer,
            iconTintColor = colors.onPrimaryContainer,
            badgeText = "$activeRecurringCount",
            onClick = { haptics.click(); onRecurring() }
        ),
        MoneyUtilitySpec(
            title = "Alerts and Reminders",
            sub = "Card bills & loan alerts",
            icon = Icons.Outlined.Notifications,
            iconContainerColor = colors.tertiaryContainer,
            iconTintColor = colors.onTertiaryContainer,
            onClick = { haptics.click(); onReminders() }
        ),
    ).filter { matches(it.title, it.sub) }

    val activeThemeLabel = when {
        themeMode == AppThemeMode.DARK && trueBlack -> "True Black"
        themeMode == AppThemeMode.DARK -> "Dark"
        themeMode == AppThemeMode.LIGHT -> "Light"
        else -> "System"
    }

    val preferenceItems = listOf(
        PreferenceSpec(
            title = "Appearance",
            sub = "Theme, dark mode & true black",
            icon = Icons.Outlined.Palette,
            iconContainerColor = colors.primaryContainer,
            iconTintColor = colors.onPrimaryContainer,
            trailing = {
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(colors.primary)
                        )
                        Text(
                            text = activeThemeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
            },
            onClick = { haptics.click(); onAppearance() }
        ),
        PreferenceSpec(
            title = "Notification Auto-Draft",
            sub = when {
                !hasNotificationAccess -> "Notification Access: Not Granted · Tap to enable"
                !autoDraftEnabled -> "Notification Access: Granted · Capture paused"
                pendingDraftCount > 0 -> "Notification Access: Granted · $pendingDraftCount pending drafts"
                else -> "Notification Access: Granted · Offline UPI & bank alerts"
            },
            icon = Icons.Outlined.NotificationsActive,
            iconContainerColor = if (hasNotificationAccess) colors.tertiaryContainer else colors.errorContainer,
            iconTintColor = if (hasNotificationAccess) colors.onTertiaryContainer else colors.onErrorContainer,
            trailing = {
                Surface(
                    shape = CircleShape,
                    color = if (hasNotificationAccess) colors.primaryContainer else colors.errorContainer
                ) {
                    Text(
                        text = if (hasNotificationAccess) "Granted" else "Not Granted",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasNotificationAccess) colors.onPrimaryContainer else colors.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            },
            onClick = { haptics.click(); onNotificationAutoDraft() }
        ),
        PreferenceSpec(
            title = "Biometric Authentication",
            sub = "Require biometrics to open SpendWise",
            icon = Icons.Outlined.Fingerprint,
            iconContainerColor = colors.secondaryContainer,
            iconTintColor = colors.onSecondaryContainer,
            trailing = {
                val thumbScale by animateFloatAsState(
                    targetValue = if (biometricEnabled) 1f else 0.92f,
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "BiometricThumbScale"
                )
                Switch(
                    checked = biometricEnabled,
                    onCheckedChange = { haptics.selection(); onBiometricPreferenceChange(it) },
                    thumbContent = {
                        Icon(
                            imageVector = if (biometricEnabled) Icons.Default.Check else Icons.Default.Close,
                            contentDescription = null,
                            modifier = Modifier
                                .size(SwitchDefaults.IconSize)
                                .graphicsLayer {
                                    scaleX = thumbScale
                                    scaleY = thumbScale
                                }
                        )
                    }
                )
            },
            onClick = { haptics.selection(); onBiometricPreferenceChange(!biometricEnabled) }
        ),
    ).filter { matches(it.title, it.sub) }

    val showDataCard = matches("Data", "Statement import, backup & restore Import Statement Backup and Restore")
    val showDataHealthCard = matches("Data Health & Balance Audit", "Ledger balance daily interest category direction orphan repair")
    val showAboutCard = matches("About", "App version, links & release info")

    val hasMoneyContent = (effectiveChip == SettingsFilterChip.ALL || effectiveChip == SettingsFilterChip.MONEY) &&
        (showAccountsHero || showCategoriesHero || showFdBanner || utilityItems.isNotEmpty())
    val hasPreferencesContent = (effectiveChip == SettingsFilterChip.ALL || effectiveChip == SettingsFilterChip.PREFERENCES) &&
        preferenceItems.isNotEmpty()
    val hasAdvancedContent = (effectiveChip == SettingsFilterChip.ALL || effectiveChip == SettingsFilterChip.DATA) &&
        (showDataCard || showDataHealthCard || showAboutCard)

    val reducedMotion = rememberReducedMotionEnabled()
    LazyColumn(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .animateContentSize(
                animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.defaultSpatialSpec(),
            ),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding + 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Settings",
                subtitle = "Workspace & preferences",
                titleStyle = MaterialTheme.typography.headlineMedium,
                subtitleMaxLines = 2,
                onBack = onBack,
                trailingContent = {
                    val helpInteraction = remember { MutableInteractionSource() }
                    FilledTonalIconButton(
                        onClick = { haptics.click(); onAbout() },
                        shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = colors.surfaceContainerHigh,
                            contentColor = colors.onSurface
                        ),
                        interactionSource = helpInteraction,
                        modifier = Modifier
                            .size(44.dp)
                            .pressScale(helpInteraction, targetScale = SpendTrackMotion.ScaleIcon)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                            contentDescription = "Help",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                },
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }

        // Pill Search Bar + Filter Chip Rail
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            "Search settings",
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = "Search",
                            tint = colors.onSurfaceVariant
                        )
                    },
                    trailingIcon = {
                        AnimatedVisibility(
                            visible = searchQuery.isNotEmpty(),
                            enter = fadeIn(tween(120, easing = SpendTrackMotion.EaseOut)) + scaleIn(initialScale = 0.92f, animationSpec = tween(120, easing = SpendTrackMotion.EaseOut)),
                            exit = fadeOut(tween(100, easing = SpendTrackMotion.EaseOut)) + scaleOut(targetScale = 0.92f, animationSpec = tween(100, easing = SpendTrackMotion.EaseOut))
                        ) {
                            IconButton(onClick = { haptics.click(); searchQuery = "" }) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Clear",
                                    tint = colors.onSurfaceVariant
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surfaceContainer,
                        unfocusedContainerColor = colors.surfaceContainer,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                    )
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(SettingsFilterChip.entries, key = { it.name }) { chip ->
                        val isSelected = selectedChip == chip && query.isEmpty()
                        val chipShape = RoundedCornerShape(if (isSelected) 24.dp else 12.dp)
                        val chipInteraction = remember { MutableInteractionSource() }
                        Surface(
                            modifier = Modifier
                                .pressScale(chipInteraction, targetScale = SpendTrackMotion.ScaleButton)
                                .clip(chipShape)
                                .clickable(interactionSource = chipInteraction, indication = null) {
                                    haptics.selection()
                                    selectedChip = chip
                                    if (query.isNotEmpty()) searchQuery = ""
                                },
                            shape = chipShape,
                            color = if (isSelected) colors.primaryContainer else colors.surfaceContainerLow
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = colors.onPrimaryContainer,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                Text(
                                    text = chip.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!hasMoneyContent && !hasPreferencesContent && !hasAdvancedContent) {
            item {
                ExpressiveEmptyStateCard(
                    title = "No settings found",
                    message = "Nothing matched \"$searchQuery\". Try another keyword.",
                    icon = Icons.Default.Search,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
        } else {
            if (hasMoneyContent) {
                item { SettingsSectionHeader("Money") }
                if (showAccountsHero || showCategoriesHero) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (showAccountsHero) {
                                SettingsSculptedHeroTile(
                                    title = "Accounts",
                                    subtitle = "Bank accounts, wallets & cards",
                                    count = accounts,
                                    icon = Icons.Outlined.AccountBalanceWallet,
                                    containerColor = colors.primaryContainer,
                                    contentColor = colors.onPrimaryContainer,
                                    subtitleColor = colors.onPrimaryContainer.copy(alpha = 0.8f),
                                    iconContainerColor = colors.onPrimaryContainer.copy(alpha = 0.12f),
                                    iconTintColor = colors.onPrimaryContainer,
                                    onClick = onAccounts,
                                    modifier = Modifier
                                        .weight(1.1f)
                                        .fillMaxHeight()
                                )
                            }
                            if (showCategoriesHero) {
                                SettingsSculptedHeroTile(
                                    title = "Categories",
                                    subtitle = "Expense & income labels",
                                    count = categories,
                                    icon = Icons.Outlined.Category,
                                    containerColor = colors.surfaceContainerHigh,
                                    contentColor = colors.onSurface,
                                    subtitleColor = colors.onSurfaceVariant,
                                    iconContainerColor = colors.secondaryContainer,
                                    iconTintColor = colors.onSecondaryContainer,
                                    onClick = onCategories,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                        }
                    }
                }
                if (showFdBanner) {
                    item {
                        SettingsFixedDepositBanner(
                            activeFdCount = activeFdCount,
                            onClick = onFixedDeposits
                        )
                    }
                }
                utilityItems.chunked(2).forEach { rowItems ->
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowItems.forEach { util ->
                                SettingsUtilityTile(
                                    title = util.title,
                                    subtitle = util.sub,
                                    icon = util.icon,
                                    iconContainerColor = util.iconContainerColor,
                                    iconTintColor = util.iconTintColor,
                                    badgeText = util.badgeText,
                                    onClick = util.onClick,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                            if (rowItems.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            if (hasPreferencesContent) {
                item { SettingsSectionHeader("Preferences") }
                item {
                    SettingsGroupCard {
                        preferenceItems.forEachIndexed { index, item ->
                            SettingsRow(
                                title = item.title,
                                sub = item.sub,
                                icon = item.icon,
                                iconContainerColor = item.iconContainerColor,
                                iconTintColor = item.iconTintColor,
                                shape = settingsSegmentShape(index, preferenceItems.size),
                                trailing = item.trailing,
                                onClick = item.onClick
                            )
                        }
                    }
                }
            }

            if (hasAdvancedContent) {
                item { SettingsSectionHeader("Advanced") }
                if (showDataCard) {
                    item {
                        val cardInteraction = remember { MutableInteractionSource() }
                        val dataShape = RoundedCornerShape(24.dp)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pressScale(cardInteraction, targetScale = SpendTrackMotion.ScaleRow)
                                .clip(dataShape)
                                .clickable(interactionSource = cardInteraction, indication = null) {
                                    haptics.click()
                                    onData()
                                },
                            shape = dataShape,
                            color = colors.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .background(colors.primaryContainer, RoundedCornerShape(14.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Storage,
                                            contentDescription = null,
                                            tint = colors.onPrimaryContainer,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "Data",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.onSurface
                                        )
                                        Text(
                                            text = "Statement import, backup & restore",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant
                                        )
                                    }
                                }

                                // Material 3 Expressive Split Button Action Bar
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val leadingShape = RoundedCornerShape(
                                        topStart = 20.dp,
                                        bottomStart = 20.dp,
                                        topEnd = 4.dp,
                                        bottomEnd = 4.dp
                                    )
                                    val trailingShape = RoundedCornerShape(
                                        topStart = 4.dp,
                                        bottomStart = 4.dp,
                                        topEnd = 20.dp,
                                        bottomEnd = 20.dp
                                    )
                                    Surface(
                                        onClick = { haptics.click(); onImportStatement() },
                                        shape = leadingShape,
                                        color = colors.primaryContainer,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 44.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.FileOpen,
                                                contentDescription = null,
                                                tint = colors.onPrimaryContainer,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = "Import Statement",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.onPrimaryContainer,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    Surface(
                                        onClick = { haptics.click(); onData() },
                                        shape = trailingShape,
                                        color = colors.secondaryContainer,
                                        modifier = Modifier.heightIn(min = 44.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "Backup and Restore",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.onSecondaryContainer,
                                                maxLines = 1
                                            )
                                            Icon(
                                                imageVector = Icons.Default.ChevronRight,
                                                contentDescription = "Open Data & backup",
                                                tint = colors.onSecondaryContainer,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (showDataHealthCard) {
                    item {
                        SettingsRow(
                            title = "Data Health & Balance Audit",
                            sub = "Verify balances, interest gaps, categories & orphans",
                            icon = Icons.Outlined.HealthAndSafety,
                            iconContainerColor = colors.tertiaryContainer,
                            iconTintColor = colors.onTertiaryContainer,
                            shape = RoundedCornerShape(24.dp),
                            containerColor = colors.surfaceContainerLow,
                            onClick = { haptics.click(); onDataHealthAudit() }
                        )
                    }
                }
                if (showAboutCard) {
                    item {
                        SettingsRow(
                            title = "About",
                            sub = "App version, links & release info",
                            icon = Icons.Outlined.Info,
                            iconContainerColor = colors.surfaceContainerHighest,
                            iconTintColor = colors.onSurfaceVariant,
                            shape = RoundedCornerShape(24.dp),
                            containerColor = colors.surfaceContainerLow,
                            trailing = if (appVersion.isNotBlank()) {
                                { SettingsCountPill("v$appVersion") }
                            } else null,
                            onClick = { haptics.click(); onAbout() }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun SummaryCard(
    title: String,
    value: String,
    sub: String,
    trend: MetricTrend? = null,
    onClick: (() -> Unit)? = null,
) {
    val isNetWorth = title == "Net Worth"
    val haptics = rememberSpendTrackHaptics()
    val cardInteraction = remember { MutableInteractionSource() }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val valueStyle = if (isNetWorth) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge
    val pillArrowStyle = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
    val pillPctStyle = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold).tabular()
    var innerWidthPx by remember { mutableIntStateOf(0) }
    val gapPx = with(density) { 8.dp.roundToPx() }
    val pillExtraPx = with(density) { 14.dp.roundToPx() }
    val fullValuePx = remember(value, valueStyle, textMeasurer, density) {
        textMeasurer.measure(value, style = valueStyle, maxLines = 1, softWrap = false).size.width
    }
    val pillPx = remember(trend, pillArrowStyle, pillPctStyle, pillExtraPx, textMeasurer, density) {
        if (trend == null) 0 else {
            val arrow = if (trend.isUp) "▲" else "▼"
            textMeasurer.measure(arrow, style = pillArrowStyle, maxLines = 1, softWrap = false).size.width +
                textMeasurer.measure("${trend.percentage}%", style = pillPctStyle, maxLines = 1, softWrap = false).size.width +
                pillExtraPx
        }
    }
    val stackTrendBelow = trend != null && innerWidthPx > 0 && (fullValuePx + gapPx + pillPx) > innerWidthPx

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier
                        .pressScale(cardInteraction, targetScale = 0.985f)
                        .clickable(interactionSource = cardInteraction, indication = null) {
                            haptics.click()
                            onClick()
                        }
                } else {
                    Modifier
                }
            ),
        shape = if (isNetWorth) MaterialTheme.shapes.extraExtraLarge else MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = if (isNetWorth) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (isNetWorth) 22.dp else 18.dp,
                    vertical = if (isNetWorth) 20.dp else 16.dp
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .onSizeChanged { innerWidthPx = it.width },
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (isNetWorth) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val reducedMotion = rememberReducedMotionEnabled()
                    AnimatedContent(
                        targetState = value,
                        transitionSpec = { SpendTrackMotion.numberTransition(reducedMotion) },
                        label = "SummaryCardValue",
                        modifier = Modifier.weight(1f, fill = false)
                    ) { targetVal ->
                        Text(
                            targetVal,
                            style = if (isNetWorth) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (isNetWorth) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (trend != null && !stackTrendBelow) {
                        MetricTrendPill(trend, onTintedContainer = isNetWorth)
                    }
                }
                if (trend != null && stackTrendBelow) {
                    MetricTrendPill(trend, onTintedContainer = isNetWorth)
                }
                if (sub.isNotBlank()) {
                    Text(
                        sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isNetWorth) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (onClick != null) {
                Spacer(Modifier.width(12.dp))
                Surface(
                    shape = CircleShape,
                    color = if (isNetWorth) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "View $title breakdown",
                            tint = if (isNetWorth) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

data class MetricTrend(
    val isPositive: Boolean,
    val isUp: Boolean = false,
    val percentage: Int = 0,
    val text: String = ""
)

@Composable internal fun MetricTrendPill(
    trend: MetricTrend,
    onTintedContainer: Boolean = false,
) {
    val isLightSurface = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val trendColor = if (trend.isPositive) {
        if (onTintedContainer && isLightSurface) Color(0xFF1B7A37) else Color(0xFF4CAF50)
    } else {
        if (onTintedContainer && isLightSurface) Color(0xFFC62828) else Color(0xFFE57373)
    }
    val pillBackground = if (onTintedContainer) {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
    } else {
        trendColor.copy(alpha = 0.14f)
    }
    val arrow = if (trend.isUp) "▲" else "▼"
    Surface(
        shape = RoundedCornerShape(100),
        color = pillBackground
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = arrow,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = trendColor,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = "${trend.percentage}%",
                style = MaterialTheme.typography.labelSmall.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = trendColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable private fun SmallMetric(
    title: String,
    value: String,
    modifier: Modifier,
    trend: MetricTrend? = null
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val baseValueStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold).tabular()
    val compactValueStyle = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold).tabular()
    val pillArrowStyle = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
    val pillPctStyle = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold).tabular()
    var innerWidthPx by remember { mutableIntStateOf(0) }

    val gapFullPx = with(density) { 6.dp.roundToPx() }
    val gapCompactPx = with(density) { 4.dp.roundToPx() }
    val pillExtraPx = with(density) { 14.dp.roundToPx() } // 5dp*2 pad + 2dp spacing + safety

    val fullValuePx = remember(value, baseValueStyle, textMeasurer, density) {
        textMeasurer.measure(value, style = baseValueStyle, maxLines = 1, softWrap = false).size.width
    }
    val compactValuePx = remember(value, compactValueStyle, textMeasurer, density) {
        textMeasurer.measure(value, style = compactValueStyle, maxLines = 1, softWrap = false).size.width
    }
    val pillTextPx = remember(trend, pillArrowStyle, pillPctStyle, pillExtraPx, textMeasurer, density) {
        if (trend == null) 0 else {
            val arrow = if (trend.isUp) "▲" else "▼"
            textMeasurer.measure(arrow, style = pillArrowStyle, maxLines = 1, softWrap = false).size.width +
                textMeasurer.measure("${trend.percentage}%", style = pillPctStyle, maxLines = 1, softWrap = false).size.width +
                pillExtraPx
        }
    }

    val fitsFullInline = trend == null || innerWidthPx == 0 || (fullValuePx + gapFullPx + pillTextPx) <= innerWidthPx
    val fitsCompactInline = !fitsFullInline && (compactValuePx + gapCompactPx + pillTextPx) <= innerWidthPx
    val stackTrendBelow = !fitsFullInline && !fitsCompactInline

    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { innerWidthPx = it.width },
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (fitsCompactInline) 4.dp else 6.dp)
                ) {
                    val reducedMotion = rememberReducedMotionEnabled()
                    AnimatedContent(
                        targetState = value,
                        transitionSpec = { SpendTrackMotion.numberTransition(reducedMotion) },
                        label = "SmallMetricValue",
                        modifier = Modifier.weight(1f, fill = false)
                    ) { targetVal ->
                        Text(
                            targetVal,
                            style = if (fitsCompactInline) {
                                MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp).tabular()
                            } else {
                                MaterialTheme.typography.titleMedium.tabular()
                            },
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (trend != null) {
                        if (!stackTrendBelow) {
                            MetricTrendPill(trend)
                        }
                    }
                }
                if (trend != null) {
                    if (stackTrendBelow) {
                        MetricTrendPill(trend)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun AccountsScreen(
    accounts: List<AccountEntity>,
    bottomContentPadding: Dp = 0.dp,
    defaultAccountId: Long? = null,
    onSetDefaultAccount: (Long?) -> Unit = {},
    onBack: () -> Unit,
    onAdd: (String, Boolean, Long, String, Long?, Int?, Int?, Long) -> Unit,
    onUpdate: (AccountEntity) -> Unit,
    onDelete: (AccountEntity) -> Unit,
    onPayCard: (AccountEntity) -> Unit,
    onPreviewBackfillInterest: (suspend (Long) -> Result<InterestBackfillPreview>)? = null,
    onApplyBackfillInterest: ((Long, (Result<InterestBackfillResult>) -> Unit) -> Unit)? = null,
    onSettings: (() -> Unit)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    var adding by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var opening by remember { mutableStateOf("") }
    var minBalance by remember { mutableStateOf("0") }
    var card by remember { mutableStateOf(false) }
    var lastFour by remember { mutableStateOf("") }; var limit by remember { mutableStateOf("") }; var cycle by remember { mutableStateOf("") }; var due by remember { mutableStateOf("") }
    var managing by remember { mutableStateOf<AccountEntity?>(null) }
    LazyColumn(
        Modifier.fillMaxSize().then(if (onSettings == null) Modifier.statusBarsPadding() else Modifier).padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Accounts",
                subtitle = "${accounts.size} total accounts",
                onBack = if (onSettings == null) onBack else null,
                trailingContent = if (onSettings != null) {
                    {
                        FilledTonalIconButton(
                            onClick = { haptics.selection(); onSettings() },
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        ) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                        }
                    }
                } else null
            )
        }
        if (adding) item {
            val reducedMotion = rememberReducedMotionEnabled()
            Card(
                modifier = Modifier.fillMaxWidth().animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Add account", style = MaterialTheme.typography.titleLarge)
                        ActionIcon(Icons.Default.Close, "Cancel", onClick = { adding = false })
                    }
                    ExpressiveConnectedButtonGroup(
                        options = listOf(false, true),
                        selected = card,
                        onSelect = { card = it },
                        label = { if (it) "Credit Card" else "Bank / Wallet" },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(if (card) "Card name" else "Account name") }, shape = MaterialTheme.shapes.medium, singleLine = true)
                    OutlinedTextField(opening, { opening = it }, Modifier.fillMaxWidth(), label = { Text(if (card) "Current outstanding (₹)" else "Opening balance (₹)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    if (!card) {
                        OutlinedTextField(
                            lastFour,
                            { lastFour = it.filter(Char::isDigit).take(4) },
                            Modifier.fillMaxWidth(),
                            label = { Text("Account last 4 digits (optional)") },
                            placeholder = { Text("e.g. 7164") },
                            supportingText = { Text("Used to match bank SMS alerts like XX7164") },
                            shape = MaterialTheme.shapes.medium,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true
                        )
                        OutlinedTextField(
                            minBalance,
                            { minBalance = it },
                            Modifier.fillMaxWidth(),
                            label = { Text("Minimum balance (AMB) (₹)") },
                            placeholder = { Text("0") },
                            supportingText = { Text("0 if account has no minimum balance requirement") },
                            shape = MaterialTheme.shapes.medium,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true
                        )
                    }
                    if (card) {
                        OutlinedTextField(lastFour, { lastFour = it.take(4) }, Modifier.fillMaxWidth(), label = { Text("Last four digits") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                        OutlinedTextField(limit, { limit = it }, Modifier.fillMaxWidth(), label = { Text("Credit limit (₹)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { OutlinedTextField(cycle, { cycle = it }, Modifier.weight(1f), label = { Text("Statement day") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true); OutlinedTextField(due, { due = it }, Modifier.weight(1f), label = { Text("Due day") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true) }
                    }
                    Button(
                        onClick = {
                            haptics.confirm()
                            val parsedMin = if (!card) parsePaise(minBalance).coerceAtLeast(0L) else 0L
                            onAdd(name.trim(), card, parsePaise(opening), lastFour, parsePaise(limit).takeIf { card && it > 0 }, cycle.toIntOrNull()?.takeIf { card && it in 1..31 }, due.toIntOrNull()?.takeIf { card && it in 1..31 }, parsedMin)
                            name = ""; opening = ""; minBalance = "0"; card = false; lastFour = ""; limit = ""; cycle = ""; due = ""; adding = false
                        },
                        enabled = name.isNotBlank(),
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) { Text("Save") }
                }
            }
        } else item {
            val addInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = { haptics.click(); adding = true },
                shapes = ButtonDefaults.shapes(),
                interactionSource = addInteraction,
                modifier = Modifier.fillMaxWidth().height(50.dp).pressScale(addInteraction)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add account or card")
            }
        }
        items(accounts, key = { it.id }) { account ->
            if (account.isCreditCard) {
                CreditCardAccountCard(
                    account = account,
                    isDefault = defaultAccountId == account.id,
                    onManage = { managing = account }
                )
            } else {
                val rateText = if (account.interestRateBps > 0) "${"%.2f".format(Locale.US, account.interestRateBps / 100.0)}% p.a." else null
                val ambText = if (account.minimumBalancePaise > 0L) "Min: ${money(account.minimumBalancePaise)}" else "Zero AMB"
                val baseSubtitle = listOfNotNull("Savings", rateText, ambText).joinToString(" · ")
                val subtitle = if (defaultAccountId == account.id) "Default · $baseSubtitle" else baseSubtitle
                ManageableCard(account.name, money(account.balancePaise), subtitle) { haptics.click(); managing = account }
            }
        }
    }
    managing?.let { managed ->
        AccountManageDialog(
            account = managed,
            isDefaultAccount = defaultAccountId == managed.id,
            onSetDefaultAccount = { shouldBeDefault ->
                if (shouldBeDefault) {
                    onSetDefaultAccount(managed.id)
                } else if (defaultAccountId == managed.id) {
                    onSetDefaultAccount(null)
                }
            },
            onDismiss = { managing = null },
            onSave = { onUpdate(it); managing = null },
            onDelete = { onDelete(managed); managing = null },
            onPayCard = { card -> managing = null; onPayCard(card) },
            onPreviewBackfillInterest = onPreviewBackfillInterest,
            onApplyBackfillInterest = onApplyBackfillInterest,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun CategoriesScreen(categories: List<CategoryEntity>, onBack: () -> Unit, onAdd: (String, Boolean, Boolean) -> Unit, onUpdate: (CategoryEntity) -> Unit, onDelete: (CategoryEntity) -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    var adding by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var income by remember { mutableStateOf(false) }
    var recordAsIncome by remember { mutableStateOf(true) }
    var showIncomeTab by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf<CategoryEntity?>(null) }
    val incomeCategories = categories.filter { it.isIncomeCategory }
    val expenseCategories = categories.filterNot { it.isIncomeCategory }
    val visibleCategories = if (showIncomeTab) incomeCategories else expenseCategories
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Categories",
                subtitle = "${categories.size} configured",
                onBack = onBack
            )
        }
        if (adding) item {
            val reducedMotion = rememberReducedMotionEnabled()
            Card(
                modifier = Modifier.fillMaxWidth().animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Add category", style = MaterialTheme.typography.titleLarge)
                        ActionIcon(Icons.Default.Close, "Cancel", onClick = { adding = false })
                    }
                    ExpressiveConnectedButtonGroup(
                        options = listOf(false, true),
                        selected = income,
                        onSelect = {
                            income = it
                            showIncomeTab = it
                        },
                        label = { if (it) "Income" else "Expense" },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Category name") }, shape = MaterialTheme.shapes.medium, singleLine = true)
                    AnimatedVisibility(visible = income) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { haptics.selection(); recordAsIncome = !recordAsIncome }
                                .padding(vertical = 4.dp)
                        ) {
                            Checkbox(recordAsIncome, { haptics.selection(); recordAsIncome = it })
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("Record as income", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Count towards monthly income (turn off for returns or refunds)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Button(
                        onClick = {
                            haptics.confirm()
                            val createdAsIncome = income
                            onAdd(name.trim(), createdAsIncome, recordAsIncome)
                            showIncomeTab = createdAsIncome
                            name = ""
                            income = false
                            recordAsIncome = true
                            adding = false
                        },
                        enabled = name.isNotBlank(),
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) { Text("Save category") }
                }
            }
        } else item {
            val addInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = {
                    haptics.click()
                    income = showIncomeTab
                    adding = true
                },
                shapes = ButtonDefaults.shapes(),
                interactionSource = addInteraction,
                modifier = Modifier.fillMaxWidth().height(50.dp).pressScale(addInteraction)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add category")
            }
        }
        item {
            ExpressiveConnectedButtonGroup(
                options = listOf(false, true),
                selected = showIncomeTab,
                onSelect = {
                    showIncomeTab = it
                    if (adding) income = it
                },
                label = { isIncome ->
                    if (isIncome) "Income (${incomeCategories.size})"
                    else "Expense (${expenseCategories.size})"
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (visibleCategories.isEmpty()) {
            item {
                Text(
                    text = if (showIncomeTab) "No income categories" else "No expense categories",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        items(visibleCategories, key = { it.id }) { category ->
            val subtitle = if (category.isDisabled) "Disabled" else ""
            ManageableCard(category.name, "", subtitle) { haptics.click(); managing = category }
        }
    }
    managing?.let { CategoryManageDialog(it, onDismiss = { managing = null }, onSave = { onUpdate(it); managing = null }, onDelete = { onDelete(it); managing = null }) }
}

@Composable private fun ManageableCard(title: String, value: String, subtitle: String, onManage: () -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    val cardInteraction = remember { MutableInteractionSource() }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(cardInteraction, targetScale = 0.985f)
            .clickable(interactionSource = cardInteraction, indication = null) {
                haptics.click()
                onManage()
            },
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (value.isNotBlank()) Text(value, style = MaterialTheme.typography.titleMedium.tabular(), fontWeight = FontWeight.Bold)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ActionIcon(Icons.Default.Edit, "Manage", onClick = onManage)
        }
    }
}

@Composable private fun CreditCardAccountCard(
    account: AccountEntity,
    isDefault: Boolean,
    onManage: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val cardInteraction = remember { MutableInteractionSource() }
    val summary = remember(account.balancePaise, account.creditLimitPaise) {
        com.spendtrack.app.ui.dashboard.CreditCardUsageCalculator.calculateForCard(account)
    }
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val statusColor = when {
        !summary.hasConfiguredLimit -> MaterialTheme.colorScheme.primary
        summary.utilizationPercent > 75f -> MaterialTheme.colorScheme.error
        summary.isOverRecommended -> if (isDark) Color(0xFFFFB74D) else Color(0xFFB45309)
        else -> MaterialTheme.colorScheme.primary
    }
    val badgeBg = when {
        !summary.hasConfiguredLimit -> MaterialTheme.colorScheme.surfaceContainerHighest
        summary.utilizationPercent > 75f -> MaterialTheme.colorScheme.errorContainer
        summary.isOverRecommended -> if (isDark) Color(0xFF4A2E00) else Color(0xFFFEF3C7)
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val badgeFg = when {
        !summary.hasConfiguredLimit -> MaterialTheme.colorScheme.onSurfaceVariant
        summary.utilizationPercent > 75f -> MaterialTheme.colorScheme.onErrorContainer
        summary.isOverRecommended -> if (isDark) Color(0xFFFFD180) else Color(0xFF92400E)
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    val cardBg = MaterialTheme.colorScheme.surfaceContainerLow
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val safeZoneTint = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    val stopColor = MaterialTheme.colorScheme.onSurface

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(cardInteraction, targetScale = 0.985f)
            .clickable(interactionSource = cardInteraction, indication = null) {
                haptics.click()
                onManage()
            },
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = cardBg)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            account.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isDefault) {
                            Surface(
                                shape = RoundedCornerShape(100),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    "Default",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            money(summary.usedPaise),
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            fontWeight = FontWeight.Bold
                        )
                        if (summary.hasConfiguredLimit) {
                            Text(
                                "used of ${money(summary.limitPaise)}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 1.dp)
                            )
                        } else {
                            Text(
                                if (account.maskedNumber.isNotBlank()) "••${account.maskedNumber} · No limit set" else "Credit card · No limit set",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 1.dp)
                            )
                        }
                    }
                }
                ActionIcon(Icons.Default.Edit, "Manage", onClick = onManage)
            }

            if (summary.hasConfiguredLimit) {
                androidx.compose.foundation.Canvas(
                    modifier = Modifier.fillMaxWidth().height(20.dp)
                ) {
                    val barHeight = 10.dp.toPx()
                    val barTop = (size.height - barHeight) / 2f
                    val radius = androidx.compose.ui.geometry.CornerRadius(barHeight / 2f, barHeight / 2f)

                    // Base track (0%..100%)
                    drawRoundRect(
                        color = trackColor,
                        topLeft = androidx.compose.ui.geometry.Offset(0f, barTop),
                        size = androidx.compose.ui.geometry.Size(size.width, barHeight),
                        cornerRadius = radius
                    )
                    // Subtle 0%..30% safe zone tint
                    val stopX = size.width * com.spendtrack.app.ui.dashboard.CreditCardUsageCalculator.RECOMMENDED_STOP_FRACTION
                    drawRoundRect(
                        color = safeZoneTint,
                        topLeft = androidx.compose.ui.geometry.Offset(0f, barTop),
                        size = androidx.compose.ui.geometry.Size(stopX, barHeight),
                        cornerRadius = radius
                    )
                    // Actual usage bar
                    if (summary.usedPaise > 0L && summary.progress > 0f) {
                        val fillWidth = (size.width * summary.progress).coerceAtLeast(barHeight)
                        drawRoundRect(
                            color = statusColor,
                            topLeft = androidx.compose.ui.geometry.Offset(0f, barTop),
                            size = androidx.compose.ui.geometry.Size(fillWidth.coerceAtMost(size.width), barHeight),
                            cornerRadius = radius
                        )
                    }
                    // 30% recommended stop marker with contrast halo
                    drawLine(
                        color = cardBg,
                        start = androidx.compose.ui.geometry.Offset(stopX, barTop - 4.dp.toPx()),
                        end = androidx.compose.ui.geometry.Offset(stopX, barTop + barHeight + 4.dp.toPx()),
                        strokeWidth = 4.5.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round
                    )
                    drawLine(
                        color = stopColor,
                        start = androidx.compose.ui.geometry.Offset(stopX, barTop - 3.dp.toPx()),
                        end = androidx.compose.ui.geometry.Offset(stopX, barTop + barHeight + 3.dp.toPx()),
                        strokeWidth = 2.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(100),
                        color = badgeBg
                    ) {
                        Text(
                            "${summary.utilizationPercentRounded}% used",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        "30% rec. stop · ${money(summary.recommendedLimitPaise)}",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun ActionIcon(icon: ImageVector, description: String, tint: Color? = null, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    FilledTonalIconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = tint ?: MaterialTheme.colorScheme.onSurface
        ),
        interactionSource = interactionSource,
        modifier = Modifier
            .size(44.dp)
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleIcon)
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(18.dp))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable fun SpendTrackBackButton(onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    FilledTonalIconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        interactionSource = interactionSource,
        modifier = Modifier
            .size(44.dp)
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleIcon)
    ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", modifier = Modifier.size(20.dp))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun AccountManageDialog(
    account: AccountEntity,
    isDefaultAccount: Boolean = false,
    onSetDefaultAccount: (Boolean) -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (AccountEntity) -> Unit,
    onDelete: () -> Unit,
    onPayCard: (AccountEntity) -> Unit,
    onPreviewBackfillInterest: (suspend (Long) -> Result<InterestBackfillPreview>)? = null,
    onApplyBackfillInterest: ((Long, (Result<InterestBackfillResult>) -> Unit) -> Unit)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    val scope = rememberCoroutineScope()
    var backfillPreview by remember(account.id) { mutableStateOf<InterestBackfillPreview?>(null) }
    var backfillBusy by remember(account.id) { mutableStateOf(false) }
    var backfillStatus by remember(account.id) { mutableStateOf<String?>(null) }
    var name by remember(account.id) { mutableStateOf(account.name) }
    var makeDefault by remember(account.id, isDefaultAccount) { mutableStateOf(isDefaultAccount) }
    var balance by remember(account.id) { mutableStateOf("%.2f".format(Locale.US, account.balancePaise / 100.0)) }
    var minBalance by remember(account.id) {
        mutableStateOf(
            if (account.minimumBalancePaise > 0) {
                if (account.minimumBalancePaise % 100L == 0L) (account.minimumBalancePaise / 100).toString()
                else "%.2f".format(Locale.US, account.minimumBalancePaise / 100.0)
            } else "0"
        )
    }
    var interestRate by remember(account.id) {
        mutableStateOf(if (account.interestRateBps > 0) "%.2f".format(Locale.US, account.interestRateBps / 100.0) else "")
    }
    var interestFreq by remember(account.id) {
        mutableStateOf(runCatching { InterestCreditFrequency.valueOf(account.interestCreditFrequency) }.getOrDefault(InterestCreditFrequency.QUARTERLY))
    }
    var lastFour by remember(account.id) { mutableStateOf(account.maskedNumber) }; var limit by remember(account.id) { mutableStateOf(account.creditLimitPaise?.let { "%.2f".format(Locale.US, it / 100.0) }.orEmpty()) }; var cycle by remember(account.id) { mutableStateOf(account.statementCycleDay?.toString().orEmpty()) }; var due by remember(account.id) { mutableStateOf(account.dueDay?.toString().orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Manage account", style = MaterialTheme.typography.titleLarge) },
        text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, shape = MaterialTheme.shapes.medium, singleLine = true)
            OutlinedTextField(balance, { balance = it }, Modifier.fillMaxWidth(), label = { Text(if (account.isCreditCard) "Current outstanding (₹)" else "Current balance (₹)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            if (!account.isCreditCard) {
                OutlinedTextField(
                    lastFour,
                    { lastFour = it.filter(Char::isDigit).take(4) },
                    Modifier.fillMaxWidth(),
                    label = { Text("Account last 4 digits (optional)") },
                    placeholder = { Text("e.g. 7164") },
                    supportingText = { Text("Used to match bank SMS alerts like XX7164") },
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                OutlinedTextField(
                    minBalance,
                    { minBalance = it },
                    Modifier.fillMaxWidth(),
                    label = { Text("Minimum balance (AMB) (₹)") },
                    placeholder = { Text("0") },
                    supportingText = { Text("Enter 0 if account has no minimum balance requirement") },
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                OutlinedTextField(interestRate, { interestRate = it }, Modifier.fillMaxWidth(), label = { Text("Interest rate (% p.a.)") }, placeholder = { Text("e.g. 3.5") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                Text("Interest posting frequency", style = MaterialTheme.typography.labelLarge)
                ExpressiveConnectedButtonGroup(
                    options = InterestCreditFrequency.entries.toList(),
                    selected = interestFreq,
                    onSelect = { interestFreq = it },
                    label = { it.displayName },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Calculated from daily closing balances and credited ${interestFreq.displayName.lowercase()}.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (SavingsInterestCalculator.isSliceSfbAccount(account)) {
                    Text(
                        "Slice SFB tracks 100% RBI Repo Rate: 5.25% p.a. (< 7 Oct 2026) and 5.50% p.a. (from 7 Oct 2026).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if ((interestFreq == InterestCreditFrequency.DAILY || SavingsInterestCalculator.isSliceSfbAccount(account)) &&
                    onPreviewBackfillInterest != null && onApplyBackfillInterest != null
                ) {
                    FilledTonalButton(
                        onClick = {
                            haptics.click()
                            backfillBusy = true
                            backfillStatus = null
                            scope.launch {
                                onPreviewBackfillInterest(account.id)
                                    .onSuccess { preview ->
                                        backfillBusy = false
                                        backfillPreview = preview
                                    }
                                    .onFailure { err ->
                                        backfillBusy = false
                                        backfillStatus = err.localizedMessage ?: "Unable to preview missing interest"
                                    }
                            }
                        },
                        enabled = !backfillBusy,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (backfillBusy) "Scanning daily ledger…" else "Recalculate & Backfill Missing Interest")
                    }
                    backfillStatus?.let { statusMsg ->
                        Text(
                            statusMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            if (account.isCreditCard) { OutlinedTextField(lastFour, { lastFour = it.take(4) }, Modifier.fillMaxWidth(), label = { Text("Last four digits") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true); OutlinedTextField(limit, { limit = it }, Modifier.fillMaxWidth(), label = { Text("Credit limit (₹)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true); Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { OutlinedTextField(cycle, { cycle = it }, Modifier.weight(1f), label = { Text("Statement day") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true); OutlinedTextField(due, { due = it }, Modifier.weight(1f), label = { Text("Due day") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true) } }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { haptics.selection(); makeDefault = !makeDefault }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Default account", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Pre-selected for new Expense, Income & From in Transfer",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = makeDefault,
                    onCheckedChange = { haptics.selection(); makeDefault = it }
                )
            }
            Text("Accounts with transactions cannot be deleted.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (account.isCreditCard) {
                    Button(
                        onClick = { haptics.click(); onPayCard(account) },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text("Pay bill")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { haptics.reject(); onDelete() },
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Delete")
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { haptics.click(); onDismiss() }, shapes = ButtonDefaults.shapes()) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = {
                                haptics.confirm()
                                onSetDefaultAccount(makeDefault)
                                val parsedMin = if (!account.isCreditCard) parsePaise(minBalance).coerceAtLeast(0L) else 0L
                                val parsedRateBps = parsePaise(interestRate).toInt().coerceAtLeast(0)
                                onSave(
                                    account.copy(
                                        name = name.trim(),
                                        balancePaise = parsePaise(balance),
                                        maskedNumber = lastFour,
                                        creditLimitPaise = parsePaise(limit).takeIf { account.isCreditCard && it > 0 },
                                        statementCycleDay = cycle.toIntOrNull()?.takeIf { account.isCreditCard && it in 1..31 },
                                        dueDay = due.toIntOrNull()?.takeIf { account.isCreditCard && it in 1..31 },
                                        minimumBalancePaise = parsedMin,
                                        interestRateBps = parsedRateBps,
                                        interestCalculationMethod = InterestCalculationMethod.DAILY.name,
                                        interestCreditFrequency = interestFreq.name
                                    )
                                )
                            },
                            enabled = name.isNotBlank(),
                            shapes = ButtonDefaults.shapes()
                        ) {
                            Text("Save")
                        }
                    }
                }
            }
        },
        dismissButton = null,
    )
    val previewDateFmt = remember { DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH) }
    backfillPreview?.let { preview ->
        val hasWork = preview.missingDays.isNotEmpty() || preview.dateShiftedRows.isNotEmpty()
        AlertDialog(
            onDismissRequest = { if (!backfillBusy) backfillPreview = null },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Daily Interest Backfill", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        preview.account.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!hasWork) {
                        Text(
                            "All daily interest postings through yesterday are present and date-aligned.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        if (preview.missingDays.isNotEmpty()) {
                            val firstDate = preview.missingDays.first().accrualDate.format(previewDateFmt)
                            val lastDate = preview.missingDays.last().accrualDate.format(previewDateFmt)
                            Text(
                                "Missing days: ${preview.missingDays.size} ($firstDate to $lastDate)",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                "Missing interest: +${money(preview.totalMissingInterestPaise)}",
                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            preview.missingDays.take(6).forEach { day ->
                                Text(
                                    "${day.accrualDate.format(previewDateFmt)} · EOD ${money(day.eodBalancePaise)} -> +${money(day.amountPaise)}",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (preview.missingDays.size > 6) {
                                Text(
                                    "… and ${preview.missingDays.size - 6} more missing days",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (preview.dateShiftedRows.isNotEmpty()) {
                            Text(
                                "Date-shifted interest entries to align (accrual + 1): ${preview.dateShiftedRows.size}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        Text(
                            "Balance: ${money(preview.currentBalancePaise)} -> ${money(preview.projectedBalancePaise)}",
                            style = MaterialTheme.typography.labelLarge.tabular(),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            },
            confirmButton = {
                if (hasWork && onApplyBackfillInterest != null) {
                    Button(
                        onClick = {
                            haptics.confirm()
                            backfillBusy = true
                            onApplyBackfillInterest(account.id) { result ->
                                backfillBusy = false
                                backfillPreview = null
                                result.onSuccess { res ->
                                    balance = "%.2f".format(Locale.US, res.newBalancePaise / 100.0)
                                    backfillStatus = "Added ${res.postedCount} missing days (+${money(res.addedInterestPaise)})" +
                                        if (res.fixedDateCount > 0) " and aligned ${res.fixedDateCount} shifted dates." else "."
                                }.onFailure { err ->
                                    backfillStatus = err.localizedMessage ?: "Backfill failed"
                                }
                            }
                        },
                        enabled = !backfillBusy,
                        shapes = ButtonDefaults.shapes()
                    ) { Text(if (backfillBusy) "Applying…" else "Apply Backfill") }
                } else {
                    TextButton(onClick = { backfillPreview = null }, shapes = ButtonDefaults.shapes()) { Text("Close") }
                }
            },
            dismissButton = {
                if (hasWork) {
                    TextButton(
                        onClick = { if (!backfillBusy) backfillPreview = null },
                        enabled = !backfillBusy,
                        shapes = ButtonDefaults.shapes()
                    ) { Text("Cancel") }
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun CategoryManageDialog(category: CategoryEntity, onDismiss: () -> Unit, onSave: (CategoryEntity) -> Unit, onDelete: () -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    var name by remember(category.id) { mutableStateOf(category.name) }
    var income by remember(category.id) { mutableStateOf(category.isIncomeCategory) }
    var recordAsIncome by remember(category.id) { mutableStateOf(category.recordAsIncome) }
    var disabled by remember(category.id) { mutableStateOf(category.isDisabled) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Manage category", style = MaterialTheme.typography.titleLarge) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Category name") }, shape = MaterialTheme.shapes.medium, singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(income, { haptics.selection(); income = it }); Text("Income category") }
            AnimatedVisibility(visible = income) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { haptics.selection(); recordAsIncome = !recordAsIncome }
                        .padding(vertical = 4.dp)
                ) {
                    Checkbox(recordAsIncome, { haptics.selection(); recordAsIncome = it })
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("Record as income", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Count towards monthly income (turn off for returns or refunds)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(disabled, { haptics.selection(); disabled = it }); Text("Disable category (hide from new transactions)") }
            Text("Default categories and categories used by transactions or budgets cannot be deleted.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } },
        confirmButton = { Button({ haptics.confirm(); onSave(category.copy(name = name.trim(), isIncomeCategory = income, isDisabled = disabled, recordAsIncome = if (income) recordAsIncome else true)) }, enabled = name.isNotBlank(), shapes = ButtonDefaults.shapes()) { Text("Save") } },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!category.isSystemFallback) {
                    TextButton(
                        onClick = { haptics.reject(); onDelete() },
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Delete")
                    }
                }
                TextButton(onClick = { haptics.click(); onDismiss() }, shapes = ButtonDefaults.shapes()) {
                    Text("Cancel")
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun BudgetsScreen(budgets: List<BudgetEntity>, categories: List<CategoryEntity>, transactions: List<TransactionEntity>, onBack: () -> Unit, onSave: (Long, String, Long) -> Unit, onDelete: (BudgetEntity) -> Unit, ensureMonth: (String) -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    val month = YearMonth.now().toString()
    LaunchedEffect(month) { ensureMonth(month) }
    val expenseCategories = categories.filterNot { it.isIncomeCategory }
    var adding by remember { mutableStateOf(false) }
    var categoryIndex by remember { mutableIntStateOf(0) }
    var categoryMenu by remember { mutableStateOf(false) }
    var limit by remember { mutableStateOf("") }
    val current = remember(budgets, month) { budgets.filter { it.monthKey == month } }
    val categoryMap = remember(categories) { categories.associateBy { it.id } }
    val monthlyCategorySpending = remember(transactions, month) {
        val parsedYm = runCatching { YearMonth.parse(month) }.getOrElse { YearMonth.now() }
        val startEpoch = parsedYm.atDay(1).toEpochDay()
        val endEpoch = parsedYm.atEndOfMonth().toEpochDay()
        val map = HashMap<Long, Long>()
        for (t in transactions) {
            if (t.type == TransactionType.EXPENSE && !t.isExcludedFromCalculations && t.dateEpochDay in startEpoch..endEpoch) {
                map[t.categoryId] = (map[t.categoryId] ?: 0L) + (t.mySharePaise ?: t.amountPaise)
            }
        }
        map
    }
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Budget",
                onBack = onBack,
                trailingContent = {
                    Surface(
                        shape = RoundedCornerShape(100),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            displayMonth(month),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            )
        }
        if (adding) item {
            val reducedMotion = rememberReducedMotionEnabled()
            Card(
                modifier = Modifier.fillMaxWidth().animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("New category budget", style = MaterialTheme.typography.titleLarge)
                        ActionIcon(Icons.Default.Close, "Cancel", onClick = { adding = false })
                    }
                    Box(Modifier.fillMaxWidth()) {
                        ExpressiveSelectionField(
                            label = "Category",
                            value = expenseCategories.getOrNull(categoryIndex)?.name ?: "Choose",
                            expanded = categoryMenu,
                            onClick = { if (expenseCategories.isNotEmpty()) categoryMenu = true }
                        )
                        DropdownMenu(categoryMenu, { categoryMenu = false }) { expenseCategories.forEachIndexed { index, category -> DropdownMenuItem({ Text(category.name) }, { haptics.selection(); categoryIndex = index; categoryMenu = false }) } }
                    }
                    OutlinedTextField(limit, { limit = it }, Modifier.fillMaxWidth(), label = { Text("Monthly limit (₹)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    Button(
                        onClick = { haptics.confirm(); expenseCategories.getOrNull(categoryIndex)?.let { onSave(it.id, month, parsePaise(limit)); limit = ""; adding = false } },
                        enabled = parsePaise(limit) > 0 && expenseCategories.isNotEmpty(),
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) { Text("Save budget") }
                }
            }
        } else item {
            val addInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = { haptics.click(); adding = true },
                shapes = ButtonDefaults.shapes(),
                interactionSource = addInteraction,
                modifier = Modifier.fillMaxWidth().height(50.dp).pressScale(addInteraction)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add budget")
            }
        }
        if (current.isEmpty()) item {
            ExpressiveEmptyStateCard(
                title = "No Budgets",
                message = "Set monthly spending caps per category to keep tabs on spending.",
                icon = Icons.Outlined.PieChart
            )
        }
        items(current, key = { it.id }) { budget ->
            val category = categoryMap[budget.categoryId]?.name ?: "Category"
            val used = monthlyCategorySpending[budget.categoryId] ?: 0L
            val progress = if (budget.limitPaise > 0) (used.toFloat() / budget.limitPaise.toFloat()).coerceIn(0f, 1f) else 0f
            val pct = if (budget.limitPaise > 0) ((used * 100.0) / budget.limitPaise).roundToInt() else 0
            val overBudget = used > budget.limitPaise
            Card(
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    category,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    shape = RoundedCornerShape(100),
                                    color = if (overBudget) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        "$pct%",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold).tabular(),
                                        color = if (overBudget) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text("${money(used)} / ${money(budget.limitPaise)}", style = MaterialTheme.typography.titleMedium.tabular(), fontWeight = FontWeight.Bold)
                        }
                        ActionIcon(Icons.Default.Delete, "Delete budget", MaterialTheme.colorScheme.error) { haptics.reject(); onDelete(budget) }
                    }
                    ExpressiveWavyProgressBar(
                        progress = progress,
                        color = if (overBudget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun LoanCard(
    loan: LoanEntity,
    onShowHistory: () -> Unit,
    onManage: () -> Unit
) {
    val haptics = rememberSpendTrackHaptics()
    val cardInteraction = remember { MutableInteractionSource() }
    val repaid = if (loan.originalPrincipalPaise > 0) ((loan.originalPrincipalPaise - loan.currentOutstandingPaise).toFloat() / loan.originalPrincipalPaise).coerceIn(0f, 1f) else 0f
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(cardInteraction, targetScale = 0.985f)
            .clickable(interactionSource = cardInteraction, indication = null) {
                haptics.click()
                onShowHistory()
            },
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(loan.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Surface(
                    shape = RoundedCornerShape(100),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        "${(repaid * 100).toInt()}% Paid",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold).tabular(),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            ExpressiveWavyProgressBar(
                progress = repaid,
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )
            Text(money(loan.currentOutstandingPaise), style = MaterialTheme.typography.titleLarge.tabular(), fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("EMI ${money(loan.emiPaise)} · Due ${LocalDate.ofEpochDay(loan.nextDueEpochDay)}", style = MaterialTheme.typography.bodySmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                ActionIcon(Icons.Default.Edit, "Manage Loan", onClick = onManage)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun LoanHistoryDialog(
    loan: LoanEntity,
    repayments: List<com.spendtrack.app.ui.ledger.LoanRepaymentRecord>,
    accounts: List<AccountEntity>,
    onDismiss: () -> Unit,
    onManageLoan: () -> Unit
) {
    val haptics = rememberSpendTrackHaptics()
    val accountNameMap = remember(accounts) { accounts.associate { it.id to it.name } }
    val repaidRatio = if (loan.originalPrincipalPaise > 0) {
        ((loan.originalPrincipalPaise - loan.currentOutstandingPaise).toFloat() / loan.originalPrincipalPaise).coerceIn(0f, 1f)
    } else 0f

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(loan.name, style = MaterialTheme.typography.titleLarge)
                Text(
                    "Repayment history",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Paid: ${money(loan.principalPaidPaise)}",
                                style = MaterialTheme.typography.labelLarge.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "${(repaidRatio * 100).toInt()}% Paid",
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            "Remaining: ${money(loan.currentOutstandingPaise)}",
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (repayments.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Text(
                            "No past repayments recorded for this loan yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(14.dp)
                        )
                    }
                } else {
                    repayments.forEach { record ->
                        val tx = record.transaction
                        val accountName = accountNameMap[tx.accountId] ?: "Account"
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        formatEpochDate(tx.dateEpochDay),
                                        style = MaterialTheme.typography.labelLarge.tabular(),
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        if (record.note.isNotBlank()) "Paid from $accountName · ${record.note}" else "Paid from $accountName",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    money(tx.amountPaise),
                                    style = MaterialTheme.typography.titleSmall.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { haptics.click(); onDismiss() }, shapes = ButtonDefaults.shapes()) {
                Text("Close")
            }
        },
        dismissButton = {
            TextButton(onClick = { haptics.click(); onManageLoan() }, shapes = ButtonDefaults.shapes()) {
                Text("Manage")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun LoanManageDialog(
    loan: LoanEntity,
    accounts: List<AccountEntity> = emptyList(),
    onDismiss: () -> Unit,
    onSave: (LoanEntity) -> Unit,
    onDelete: () -> Unit,
    onRepay: (Long, Long) -> Unit
) {
    val haptics = rememberSpendTrackHaptics()
    var name by remember(loan.id) { mutableStateOf(loan.name) }
    var repayment by remember(loan.id) { mutableStateOf("") }
    val paymentAccounts = remember(accounts) { accounts.filterNot { it.isCreditCard } }
    var selectedAccountIndex by remember(paymentAccounts) { mutableIntStateOf(0) }
    var accountMenuExpanded by remember { mutableStateOf(false) }
    val selectedAccount = paymentAccounts.getOrNull(selectedAccountIndex)
    val repaymentPaise = parsePaise(repayment).coerceAtMost(loan.currentOutstandingPaise)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Manage Loan", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Loan name") }, shape = MaterialTheme.shapes.medium, singleLine = true)
                OutlinedTextField(
                    repayment,
                    { repayment = it },
                    Modifier.fillMaxWidth(),
                    label = { Text("Principal repayment / EMI (₹)") },
                    placeholder = { if (loan.emiPaise > 0) Text("EMI: ${money(loan.emiPaise)}") },
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                if (paymentAccounts.isNotEmpty()) {
                    Box(Modifier.fillMaxWidth()) {
                        ExpressiveSelectionField(
                            label = "Pay from",
                            value = selectedAccount?.name ?: "Select account",
                            expanded = accountMenuExpanded,
                            onClick = { accountMenuExpanded = true }
                        )
                        DropdownMenu(
                            expanded = accountMenuExpanded,
                            onDismissRequest = { accountMenuExpanded = false }
                        ) {
                            paymentAccounts.forEachIndexed { index, acc ->
                                DropdownMenuItem(
                                    text = { Text("${acc.name} (${money(acc.balancePaise)})") },
                                    onClick = {
                                        haptics.selection()
                                        selectedAccountIndex = index
                                        accountMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                Text("Outstanding: ${money(loan.currentOutstandingPaise)} · Paid: ${money(loan.principalPaidPaise)}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall.tabular())
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (repaymentPaise > 0 && selectedAccount != null) {
                    Button(
                        onClick = {
                            haptics.confirm()
                            onRepay(selectedAccount.id, repaymentPaise)
                        },
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text("Pay ${money(repaymentPaise)}")
                    }
                }
                TextButton(
                    onClick = {
                        haptics.confirm()
                        onSave(loan.copy(name = name.trim()))
                    },
                    enabled = name.isNotBlank(),
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text("Save")
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { haptics.reject(); onDelete() },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text("Delete")
                }
                TextButton(onClick = { haptics.click(); onDismiss() }, shapes = ButtonDefaults.shapes()) {
                    Text("Cancel")
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun OwedManageDialog(
    owed: OwedEntity,
    onDismiss: () -> Unit,
    onSave: (OwedEntity) -> Unit,
    onDelete: () -> Unit,
    onOpenSettle: (() -> Unit)? = null
) {
    val haptics = rememberSpendTrackHaptics()
    var person by remember(owed.id) { mutableStateOf(owed.personName) }
    var note by remember(owed.id) { mutableStateOf(owed.note) }
    val isIncoming = owed.direction == OwedDirection.OWED_TO_ME

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Manage Owed Entry", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (isIncoming) "Owed to you" else "You owe",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = money(owed.amountPaise),
                            style = MaterialTheme.typography.titleLarge.tabular(),
                            fontWeight = FontWeight.Bold
                        )
                        if (owed.repaidAmountPaise > 0) {
                            Text(
                                text = "Already repaid: ${money(owed.repaidAmountPaise)}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = person,
                    onValueChange = { person = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Person") },
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Note") },
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true
                )

                if (owed.amountPaise > 0 && onOpenSettle != null) {
                    Button(
                        onClick = {
                            haptics.click()
                            onOpenSettle()
                        },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Record Settlement")
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { haptics.click(); onDismiss() }, shapes = ButtonDefaults.shapes()) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        haptics.confirm()
                        onSave(owed.copy(personName = person.trim(), note = note.trim()))
                    },
                    enabled = person.isNotBlank(),
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text("Save")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = { haptics.reject(); onDelete() },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                shapes = ButtonDefaults.shapes()
            ) {
                Text("Delete")
            }
        }
    )
}

private enum class SettleUpTab { RECORD_NEW, LINK_EXISTING }

@Composable private fun SettleOwedDialog(
    owed: OwedEntity,
    accounts: List<AccountEntity> = emptyList(),
    personSummary: PersonLedgerSummary? = null,
    transactions: List<TransactionEntity> = emptyList(),
    linkedTransactionIds: Set<Long> = emptySet(),
    onDismiss: () -> Unit,
    onSettle: (Long, Long) -> Unit,
    onLinkExisting: ((Long) -> Unit)? = null,
) {
    val isIncoming = owed.direction == OwedDirection.OWED_TO_ME
    SettleBalanceBottomSheet(
        title = "Settle Up with ${owed.personName}",
        subtitle = if (isIncoming) {
            "Receive settlement from ${owed.personName}"
        } else {
            "Pay settlement to ${owed.personName}"
        },
        maxAmountPaise = owed.amountPaise,
        isIncoming = isIncoming,
        accounts = accounts,
        itemKey = "owed_${owed.id}",
        personSummary = personSummary,
        transactions = transactions,
        linkedTransactionIds = linkedTransactionIds,
        onDismiss = onDismiss,
        onSettle = onSettle,
        onLinkExisting = onLinkExisting,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun SettleBalanceBottomSheet(
    title: String,
    subtitle: String,
    maxAmountPaise: Long,
    isIncoming: Boolean,
    accounts: List<AccountEntity>,
    itemKey: Any,
    personSummary: PersonLedgerSummary? = null,
    transactions: List<TransactionEntity> = emptyList(),
    linkedTransactionIds: Set<Long> = emptySet(),
    onDismiss: () -> Unit,
    onSettle: (Long, Long) -> Unit,
    onLinkExisting: ((Long) -> Unit)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val canLinkExisting = onLinkExisting != null && personSummary != null && personSummary.netDirection != null
    var activeTab by remember(itemKey) { mutableStateOf(SettleUpTab.RECORD_NEW) }

    val eligibleAccounts = remember(accounts, isIncoming) {
        if (isIncoming) accounts else accounts.filterNot { it.isCreditCard }
    }
    var selectedAccountIndex by remember(eligibleAccounts) { mutableIntStateOf(0) }
    var accountMenuExpanded by remember { mutableStateOf(false) }
    val selectedAccount = eligibleAccounts.getOrNull(selectedAccountIndex)

    var isFullSettlement by remember(itemKey) { mutableStateOf(true) }
    var customAmountText by remember(itemKey) { mutableStateOf("") }
    val effectivePaise = if (isFullSettlement) {
        maxAmountPaise
    } else {
        parsePaise(customAmountText).coerceAtMost(maxAmountPaise)
    }

    var searchQuery by remember(itemKey) { mutableStateOf("") }
    var selectedTxId by remember(itemKey) { mutableStateOf<Long?>(null) }
    val accountMap = remember(accounts) { accounts.associateBy { it.id } }
    val allEligibleTransactions = remember(personSummary, transactions, linkedTransactionIds) {
        SettlementTransactionMatcher.findEligibleTransactions(
            personSummary = personSummary,
            transactions = transactions,
            linkedTransactionIds = linkedTransactionIds,
        )
    }
    val filteredEligibleTransactions = remember(allEligibleTransactions, searchQuery, accountMap) {
        val q = searchQuery.trim()
        if (q.isBlank()) allEligibleTransactions
        else allEligibleTransactions.filter { candidate ->
            val tx = candidate.transaction
            val accName = accountMap[tx.accountId]?.name.orEmpty()
            val formattedAmt = money(tx.amountPaise)
            val formattedDate = formatDdMmmYyyy(tx.dateEpochDay)
            tx.description.contains(q, ignoreCase = true) ||
                accName.contains(q, ignoreCase = true) ||
                formattedAmt.contains(q, ignoreCase = true) ||
                formattedDate.contains(q, ignoreCase = true)
        }
    }
    val selectedCandidate = remember(filteredEligibleTransactions, allEligibleTransactions, selectedTxId) {
        selectedTxId?.let { id -> allEligibleTransactions.firstOrNull { it.transaction.id == id } }
    }
    val personOwedBalance = personSummary?.netAmountPaise ?: maxAmountPaise

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraExtraLarge
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            if (canLinkExisting) {
                ExpressiveConnectedButtonGroup(
                    options = listOf(SettleUpTab.RECORD_NEW, SettleUpTab.LINK_EXISTING),
                    selected = activeTab,
                    onSelect = { activeTab = it },
                    label = { tab ->
                        when (tab) {
                            SettleUpTab.RECORD_NEW -> "Create New Entry"
                            SettleUpTab.LINK_EXISTING -> "Link Existing Transaction"
                        }
                    },
                    textStyle = MaterialTheme.typography.labelMedium,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (activeTab == SettleUpTab.RECORD_NEW || !canLinkExisting) {
                ExpressiveConnectedButtonGroup(
                    options = listOf(true, false),
                    selected = isFullSettlement,
                    onSelect = { full ->
                        isFullSettlement = full
                        if (full) customAmountText = ""
                    },
                    label = { full -> if (full) "Full (${money(maxAmountPaise)})" else "Custom" },
                    modifier = Modifier.fillMaxWidth()
                )

                if (!isFullSettlement) {
                    OutlinedTextField(
                        value = customAmountText,
                        onValueChange = { customAmountText = it },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Start),
                        label = { Text("Custom amount (₹)") },
                        placeholder = { Text("Max: ${money(maxAmountPaise)}") },
                        shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                }

                if (eligibleAccounts.isNotEmpty()) {
                    Box(Modifier.fillMaxWidth()) {
                        ExpressiveSelectionField(
                            label = if (isIncoming) "Deposit to" else "Pay from",
                            value = selectedAccount?.name ?: "Select account",
                            expanded = accountMenuExpanded,
                            onClick = { accountMenuExpanded = true }
                        )
                        DropdownMenu(
                            expanded = accountMenuExpanded,
                            onDismissRequest = { accountMenuExpanded = false }
                        ) {
                            eligibleAccounts.forEachIndexed { index, acc ->
                                DropdownMenuItem(
                                    text = { Text("${acc.name} (${money(acc.balancePaise)})") },
                                    onClick = {
                                        haptics.selection()
                                        selectedAccountIndex = index
                                        accountMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        if (effectivePaise > 0 && selectedAccount != null) {
                            haptics.confirm()
                            onSettle(effectivePaise, selectedAccount.id)
                        }
                    },
                    enabled = effectivePaise > 0 && selectedAccount != null,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text("Confirm (${money(effectivePaise)})")
                }
            } else {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Search recent transactions (last 90 days)") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (searchQuery.isNotBlank()) {
                        {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search")
                            }
                        }
                    } else null,
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true
                )

                if (filteredEligibleTransactions.isEmpty()) {
                    ExpressiveEmptyStateCard(
                        title = "No eligible transactions",
                        message = if (isIncoming) {
                            "No unlinked Income transactions found in the last 90 days."
                        } else {
                            "No unlinked Expense transactions found in the last 90 days."
                        },
                        icon = Icons.Outlined.Link
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredEligibleTransactions, key = { it.transaction.id }) { candidate ->
                            val tx = candidate.transaction
                            val acc = accountMap[tx.accountId]
                            val isSelected = selectedTxId == tx.id
                            val isOver = tx.amountPaise > personOwedBalance
                            val accDisplay = acc?.let {
                                if (it.maskedNumber.isNotBlank()) "${it.name} - ${it.maskedNumber.takeLast(4)}" else it.name
                            } ?: "Account"
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        haptics.selection()
                                        selectedTxId = tx.id
                                    },
                                shape = MaterialTheme.shapes.large,
                                border = if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLow
                                    }
                                )
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = tx.description.ifBlank { "Transaction" },
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (candidate.isExactAmountMatch || candidate.isBestMatch) {
                                                Surface(
                                                    shape = RoundedCornerShape(100),
                                                    color = MaterialTheme.colorScheme.primaryContainer
                                                ) {
                                                    Text(
                                                        text = if (candidate.isExactAmountMatch) "Exact Match" else "Best Match",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = if (isIncoming) "+${money(tx.amountPaise)}" else "−${money(tx.amountPaise)}",
                                            style = MaterialTheme.typography.titleSmall.tabular(),
                                            fontWeight = FontWeight.Bold,
                                            color = if (isIncoming) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = "$accDisplay · ${formatDdMmmYyyy(tx.dateEpochDay)}",
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val preview = when {
                                        isOver -> "Exceeds balance by ${money(tx.amountPaise - personOwedBalance)}"
                                        tx.amountPaise == personOwedBalance -> "Fully settles balance"
                                        else -> "Remaining after link: ${money(personOwedBalance - tx.amountPaise)}"
                                    }
                                    Text(
                                        text = preview,
                                        style = MaterialTheme.typography.labelSmall.tabular(),
                                        color = if (isOver) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        }
                    }
                }

                if (selectedCandidate != null && selectedCandidate.transaction.amountPaise > personOwedBalance) {
                    val overPaise = selectedCandidate.transaction.amountPaise - personOwedBalance
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Warning: ${money(selectedCandidate.transaction.amountPaise)} exceeds the current owed balance of ${money(personOwedBalance)} by ${money(overPaise)}.",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                Button(
                    onClick = {
                        selectedCandidate?.let { candidate ->
                            haptics.confirm()
                            onLinkExisting(candidate.transaction.id)
                        }
                    },
                    enabled = selectedCandidate != null,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text(
                        if (selectedCandidate != null) {
                            "Link & Settle ${money(selectedCandidate.transaction.amountPaise)}"
                        } else {
                            "Select a transaction to link"
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun LoanOwedActionDialog(onLoan: () -> Unit, onOwed: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraExtraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 8.dp,
            shadowElevation = 16.dp,
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Add Entry", style = MaterialTheme.typography.headlineSmall)
                    ActionIcon(Icons.Default.Close, "Close", onClick = onDismiss)
                }
                ExpressiveActionCard("Loan", "Track a loan balance & EMIs", onLoan)
                ExpressiveActionCard("Personal Owed", "Track money shared between people", onOwed)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun ExpressiveActionCard(title: String, detail: String, onClick: () -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    val interaction = remember { MutableInteractionSource() }
    val isLoan = title == "Loan"
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interaction)
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable(interactionSource = interaction, indication = null) {
                haptics.click()
                onClick()
            },
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.secondaryContainer,
        tonalElevation = 2.dp,
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ExpressiveTonalIconBadge(
                icon = if (isLoan) Icons.Rounded.AccountBalance else Icons.Outlined.People,
                contentDescription = null,
                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                contentColor = MaterialTheme.colorScheme.primary,
                polygon = if (isLoan) MaterialShapes.Cookie9Sided else MaterialShapes.Clover4Leaf,
                size = 46.dp,
                iconSize = 22.dp
            )
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f))
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun AddLoanScreen(onBack: () -> Unit, onSave: (LoanEntity) -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    var name by remember { mutableStateOf("") }; var principal by remember { mutableStateOf("") }; var outstanding by remember { mutableStateOf("") }
    var interest by remember { mutableStateOf("") }; var emi by remember { mutableStateOf("") }; var tenure by remember { mutableStateOf("") }; var includeNetWorth by remember { mutableStateOf(true) }
    var dueEpochDay by remember { mutableLongStateOf(LocalDate.now().plusMonths(1).toEpochDay()) }
    var showDatePicker by remember { mutableStateOf(false) }
    val toPaise = { value: String -> parsePaise(value) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 20.dp).padding(bottom = 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.height(8.dp))
        ExpressiveScreenHeader(
            title = "Add loan",
            subtitle = "Track principal, EMI & payoff progress",
            onBack = onBack
        )
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Loan name") }, shape = MaterialTheme.shapes.medium, singleLine = true)
        OutlinedTextField(principal, { principal = it }, Modifier.fillMaxWidth(), label = { Text("Original principal (₹)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
        OutlinedTextField(outstanding, { outstanding = it }, Modifier.fillMaxWidth(), label = { Text("Current outstanding (₹)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(interest, { interest = it }, Modifier.weight(1f), label = { Text("Interest rate (%)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            OutlinedTextField(tenure, { tenure = it }, Modifier.weight(1f), label = { Text("Tenure (mo)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
        }
        OutlinedTextField(emi, { emi = it }, Modifier.fillMaxWidth(), label = { Text("EMI (₹)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
        ExpressiveDateButton(
            label = "Next due date",
            dateText = formatDate(dueEpochDay),
            onClick = { showDatePicker = true }
        )
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.fillMaxWidth().clickable { haptics.selection(); includeNetWorth = !includeNetWorth }.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(includeNetWorth, { haptics.selection(); includeNetWorth = it })
                Spacer(Modifier.width(4.dp))
                Text("Include in net worth", style = MaterialTheme.typography.bodyLarge)
            }
        }
        val saveInteraction = remember { MutableInteractionSource() }
        Button(
            onClick = { haptics.confirm(); onSave(LoanEntity(name = name.trim(), originalPrincipalPaise = toPaise(principal), currentOutstandingPaise = toPaise(outstanding), interestRateBps = parsePercentBps(interest), emiPaise = toPaise(emi), nextDueEpochDay = dueEpochDay, remainingTenureMonths = tenure.toIntOrNull() ?: 0, principalPaidPaise = (toPaise(principal) - toPaise(outstanding)).coerceAtLeast(0), interestPaidPaise = 0, includeInNetWorth = includeNetWorth)) },
            enabled = name.isNotBlank() && toPaise(principal) > 0 && toPaise(outstanding) >= 0,
            shapes = ButtonDefaults.shapes(),
            interactionSource = saveInteraction,
            modifier = Modifier.fillMaxWidth().height(52.dp).pressScale(saveInteraction)
        ) { Text("Save Loan") }
    }
    if (showDatePicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = LocalDate.ofEpochDay(dueEpochDay).atStartOfDay().toInstant(java.time.ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(onDismissRequest = { showDatePicker = false }, confirmButton = { TextButton({ haptics.confirm(); pickerState.selectedDateMillis?.let { dueEpochDay = java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneOffset.UTC).toLocalDate().toEpochDay() }; showDatePicker = false }) { Text("OK") } }, dismissButton = { TextButton({ showDatePicker = false }) { Text("Cancel") } }) { DatePicker(state = pickerState) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun AddOwedScreen(people: List<PersonEntity>, onBack: () -> Unit, onSave: (OwedEntity) -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    var person by remember { mutableStateOf("") }; var amount by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }; var owesMe by remember { mutableStateOf(true) }
    var personMenu by remember { mutableStateOf(false) }
    val paise = parsePaise(amount)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 20.dp).padding(bottom = 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.height(8.dp))
        ExpressiveScreenHeader(
            title = "Add owed entry",
            subtitle = "Track shared IOUs and settlements",
            onBack = onBack
        )
        Box(Modifier.fillMaxWidth()) {
            ExpressiveSelectionField(
                label = "Person",
                value = person.ifBlank { "Choose person" },
                expanded = personMenu,
                onClick = { personMenu = true }
            )
            DropdownMenu(expanded = personMenu, onDismissRequest = { personMenu = false }) {
                people.forEach { entry ->
                    DropdownMenuItem(text = { Text(entry.name) }, onClick = { haptics.selection(); person = entry.name; personMenu = false })
                }
            }
        }
        OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount (₹)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
        OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Note") }, shape = MaterialTheme.shapes.medium, singleLine = true)
        ExpressiveConnectedButtonGroup(
            options = listOf(true, false),
            selected = owesMe,
            onSelect = { owesMe = it },
            label = { if (it) "Owes you" else "You owe" },
            modifier = Modifier.fillMaxWidth()
        )
        if (people.isEmpty()) Text("Add a person in Settings → Shared Expenses first.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.weight(1f))
        val saveInteraction = remember { MutableInteractionSource() }
        Button(
            onClick = { haptics.confirm(); onSave(OwedEntity(personName = person, amountPaise = paise, direction = if (owesMe) OwedDirection.OWED_TO_ME else OwedDirection.I_OWE, note = note.trim())) },
            enabled = people.any { it.name == person } && paise > 0,
            shapes = ButtonDefaults.shapes(),
            interactionSource = saveInteraction,
            modifier = Modifier.fillMaxWidth().height(52.dp).pressScale(saveInteraction)
        ) { Text("Save Entry") }
    }
}

private enum class CardPaymentMode { STATEMENT, FULL, CUSTOM }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CardPaymentScreen(
    accounts: List<AccountEntity>,
    transactions: List<TransactionEntity> = emptyList(),
    initialCardId: Long? = null,
    initialAmountPaise: Long? = null,
    onBack: () -> Unit,
    onPay: (Long, Long, Long) -> Unit
) {
    val haptics = rememberSpendTrackHaptics()
    val cards = accounts.filter { it.isCreditCard && it.balancePaise > 0 }
    val sources = accounts.filterNot { it.isCreditCard }
    val initialCardIndex = remember(cards, initialCardId) {
        val found = cards.indexOfFirst { it.id == initialCardId }
        if (found >= 0) found else 0
    }
    var cardIndex by remember(initialCardIndex) { mutableIntStateOf(initialCardIndex) }
    var sourceIndex by remember { mutableIntStateOf(0) }
    var cardMenu by remember { mutableStateOf(false) }
    var sourceMenu by remember { mutableStateOf(false) }

    val card = cards.getOrNull(cardIndex)
    val source = sources.getOrNull(sourceIndex)

    val pendingBill = remember(card, transactions) {
        card?.let { CreditCardBillCalculator.calculatePendingBill(it, transactions) }
    }
    val statementAmountPaise = remember(pendingBill, card, initialAmountPaise) {
        val calculated = pendingBill?.statementAmountPaise
        if (calculated != null && calculated > 0L) calculated
        else if (initialAmountPaise != null && initialAmountPaise > 0L) initialAmountPaise
        else card?.balancePaise ?: 0L
    }
    val fullOutstandingPaise = card?.balancePaise ?: 0L

    var paymentMode by remember(card?.id, statementAmountPaise) {
        mutableStateOf(CardPaymentMode.STATEMENT)
    }
    var customAmount by remember(card?.id) { mutableStateOf("") }

    val amountPaise = when (paymentMode) {
        CardPaymentMode.STATEMENT -> statementAmountPaise
        CardPaymentMode.FULL -> fullOutstandingPaise
        CardPaymentMode.CUSTOM -> parsePaise(customAmount)
    }

    val availableModes = if (fullOutstandingPaise > statementAmountPaise && statementAmountPaise > 0L) {
        listOf(CardPaymentMode.STATEMENT, CardPaymentMode.FULL, CardPaymentMode.CUSTOM)
    } else {
        listOf(CardPaymentMode.STATEMENT, CardPaymentMode.CUSTOM)
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 16.dp)
    ) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            ExpressiveScreenHeader(
                title = "Pay Card Bill",
                subtitle = card?.name,
                onBack = onBack
            )

            // Card selector
            Box(Modifier.fillMaxWidth()) {
                ExpressiveSelectionField(
                    label = "Credit card",
                    value = card?.name ?: "No card due",
                    supportingText = card?.let { "Statement: ${money(statementAmountPaise)}" },
                    leadingIcon = Icons.Default.Payments,
                    leadingTint = MaterialTheme.colorScheme.error,
                    expanded = cardMenu,
                    onClick = { if (cards.isNotEmpty()) cardMenu = true }
                )
                DropdownMenu(cardMenu, { cardMenu = false }) {
                    cards.forEachIndexed { index, item ->
                        val itemBill = CreditCardBillCalculator.calculatePendingBill(item, transactions)
                        val billAmt = itemBill?.statementAmountPaise ?: item.balancePaise
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(item.name, fontWeight = FontWeight.Medium)
                                    Text("Statement: ${money(billAmt)} · Total: ${money(item.balancePaise)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            onClick = {
                                haptics.selection()
                                cardIndex = index
                                cardMenu = false
                            }
                        )
                    }
                }
            }

            // Pay From Source Account
            Box(Modifier.fillMaxWidth()) {
                ExpressiveSelectionField(
                    label = "Pay from",
                    value = source?.name ?: "No account",
                    supportingText = source?.let { "Available: ${money(it.balancePaise)}" },
                    leadingIcon = Icons.Rounded.AccountBalance,
                    leadingTint = MaterialTheme.colorScheme.primary,
                    expanded = sourceMenu,
                    onClick = { if (sources.isNotEmpty()) sourceMenu = true }
                )
                DropdownMenu(sourceMenu, { sourceMenu = false }) {
                    sources.forEachIndexed { index, item ->
                        DropdownMenuItem(
                            text = {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(item.name)
                                    Text(money(item.balancePaise), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            onClick = {
                                haptics.selection()
                                sourceIndex = index
                                sourceMenu = false
                            }
                        )
                    }
                }
            }

            // Amount options
            ExpressiveConnectedButtonGroup(
                options = availableModes,
                selected = paymentMode,
                onSelect = { paymentMode = it },
                label = {
                    when (it) {
                        CardPaymentMode.STATEMENT -> "Statement"
                        CardPaymentMode.FULL -> "Full balance"
                        CardPaymentMode.CUSTOM -> "Custom"
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            // Amount details card
            val reducedMotion = rememberReducedMotionEnabled()
            Column(Modifier.fillMaxWidth().animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion))) {
                when (paymentMode) {
                    CardPaymentMode.STATEMENT -> {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.extraLarge,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f))
                        ) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "Statement Bill Amount",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    money(statementAmountPaise),
                                    style = MaterialTheme.typography.headlineMedium.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error
                                )
                                if (fullOutstandingPaise > statementAmountPaise) {
                                    val unbilled = fullOutstandingPaise - statementAmountPaise
                                    Text(
                                        "Total card balance: ${money(fullOutstandingPaise)} (${money(unbilled)} unbilled post-statement charges)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    CardPaymentMode.FULL -> {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.extraLarge,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                        ) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "Full Outstanding Balance",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    money(fullOutstandingPaise),
                                    style = MaterialTheme.typography.headlineMedium.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "Includes all posted transactions to date",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    CardPaymentMode.CUSTOM -> {
                        OutlinedTextField(
                            value = customAmount,
                            onValueChange = { customAmount = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Payment amount (₹)") },
                            placeholder = { Text(formatPaiseInput(statementAmountPaise)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = MaterialTheme.shapes.medium
                        )
                    }
                }
            }
        }

        // Docked Action Button at the bottom
        val payInteraction = remember { MutableInteractionSource() }
        Button(
            onClick = {
                haptics.confirm()
                onPay(card!!.id, source!!.id, amountPaise)
            },
            enabled = card != null && source != null && amountPaise in 1..fullOutstandingPaise,
            shapes = ButtonDefaults.shapes(),
            interactionSource = payInteraction,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .pressScale(payInteraction),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        ) {
            Text(
                if (amountPaise > 0) "Pay ${money(amountPaise)}" else "Pay Bill",
                style = MaterialTheme.typography.titleMedium.tabular(),
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private fun TransactionAmountRange.toLabel(): String = when {
    minimumPaise != null && maximumPaise != null -> "${money(minimumPaise)} – ${money(maximumPaise)}"
    minimumPaise != null -> "From ${money(minimumPaise)}"
    maximumPaise != null -> "Up to ${money(maximumPaise)}"
    else -> "Amount Range"
}

private fun displayMonth(ym: YearMonth): String = "${ym.month.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())} ${ym.year}"
private fun displayMonth(ymString: String): String = runCatching { displayMonth(YearMonth.parse(ymString)) }.getOrDefault(ymString)
private fun formatDate(epochDay: Long): String = formatEpochDate(epochDay)
