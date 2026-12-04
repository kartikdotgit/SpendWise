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
import com.spendtrack.app.ui.screens.AccountsScreen
import com.spendtrack.app.ui.screens.AddLoanScreen
import com.spendtrack.app.ui.screens.AddOwedScreen
import com.spendtrack.app.ui.screens.AppearanceScreen
import com.spendtrack.app.ui.screens.BiometricLockScreen
import com.spendtrack.app.ui.screens.BudgetsScreen
import com.spendtrack.app.ui.screens.CardPaymentScreen
import com.spendtrack.app.ui.screens.CategoriesScreen
import com.spendtrack.app.ui.screens.Dashboard
import com.spendtrack.app.ui.screens.DataHealthAuditScreen
import com.spendtrack.app.ui.screens.DataScreen
import com.spendtrack.app.ui.screens.LoanOwedActionDialog
import com.spendtrack.app.ui.screens.LoansOwed
import com.spendtrack.app.ui.screens.PersonLedgerDetailScreen
import com.spendtrack.app.ui.screens.RemindersScreen
import com.spendtrack.app.ui.screens.Settings
import com.spendtrack.app.ui.screens.SharedExpensesPeopleScreen
import com.spendtrack.app.ui.screens.Spending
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
                                onSettleOwedWithRoundOff = { owedId, actualAmount, accId ->
                                    viewModel.settleOwedWithRoundOff(owedId, actualAmount, accId)
                                },
                                onSettlePersonNet = { personKey, amount, accId -> viewModel.settlePersonNet(personKey, amount, accId) },
                                onSettlePersonWithRoundOff = { personKey, actualAmount, accId ->
                                    viewModel.settlePersonWithRoundOff(personKey, actualAmount, accId)
                                },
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
                        val breakdown = remember(accounts, transactions, fixedDeposits, loans, owed, settlementAllocations, currentDashboardMonth) {
                            NetWorthCalculator.calculate(
                                accounts = accounts,
                                transactions = transactions,
                                fixedDeposits = fixedDeposits,
                                loans = loans,
                                owed = owed,
                                selectedMonth = currentDashboardMonth,
                                settlementAllocations = settlementAllocations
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
                                                    settlementAllocations = settlementAllocations,
                                                    remove = { txId, deleteGroup -> viewModel.deleteTransaction(txId, deleteGroup) },
                                                    bottomContentPadding = bottomContentPadding,
                                                    listState = spendingListState,
                                                    query = spendingQuery,
                                                    onQueryChange = { spendingQuery = it },
                                                    categoryFilter = spendingCategoryFilter,
                                                    onCategoryFilterChange = { spendingCategoryFilter = it },
                                                    accountFilter = spendingAccountFilter,
                                                    onAccountFilterChange = { spendingAccountFilter = it },
                                                    kindFilter = currentKindFilter,
                                                    onKindFilterChange = { newKind ->
                                                        spendingKindFilter = newKind.name
                                                        val selectedCategory = categories.firstOrNull { it.id == spendingCategoryFilter }
                                                        if (selectedCategory != null &&
                                                            selectedCategory !in filterSpendingCategoryOptions(categories, newKind)
                                                        ) {
                                                            spendingCategoryFilter = null
                                                        }
                                                    },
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
                val maxTabPosition = (topLevelDestinations.size - 1).toFloat()
                val selectedTabIndex by remember(pagerState) {
                    derivedStateOf {
                        (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                            .coerceIn(0f, maxTabPosition)
                            .roundToInt()
                            .coerceIn(0, topLevelDestinations.lastIndex)
                    }
                }
                val slotWidthDp = 54.dp
                val slotHeightDp = 46.dp
                val slotGapDp = 6.dp
                val slotPitchPx = with(LocalDensity.current) { (slotWidthDp + slotGapDp).toPx() }
                Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    // Composite-only sliding capsule indicator synced directly with pager scroll progress
                    Box(
                        modifier = Modifier
                            .size(width = slotWidthDp, height = slotHeightDp)
                            .graphicsLayer {
                                val pagerPosition = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                                    .coerceIn(0f, maxTabPosition)
                                translationX = pagerPosition * slotPitchPx
                            }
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

internal fun resolveLinkedSettlementPersonByTxId(
    owed: List<OwedEntity>,
    settlementAllocations: List<SettlementAllocationEntity>,
    transactions: List<TransactionEntity> = emptyList(),
): Map<Long, String> = buildMap {
    settlementAllocations.forEach { alloc ->
        if (alloc.personName.isNotBlank()) {
            putIfAbsent(alloc.settlementTransactionId, alloc.personName)
        }
    }
    owed.forEach { entry ->
        val txId = entry.linkedTransactionId ?: return@forEach
        if (entry.personName.isNotBlank()) {
            putIfAbsent(txId, entry.personName)
        }
    }
    if (transactions.isNotEmpty()) {
        val personByGroup = HashMap<String, String>()
        transactions.forEach { tx ->
            val groupId = tx.settlementGroupId?.takeIf { it.isNotBlank() } ?: return@forEach
            val resolvedPerson = this[tx.id]
            if (!resolvedPerson.isNullOrBlank()) {
                personByGroup.putIfAbsent(groupId, resolvedPerson)
            }
        }
        transactions.forEach { tx ->
            val groupId = tx.settlementGroupId?.takeIf { it.isNotBlank() } ?: return@forEach
            val groupPerson = personByGroup[groupId] ?: return@forEach
            putIfAbsent(tx.id, groupPerson)
        }
    }
}

internal fun filterSpendingCategoryOptions(
    categories: List<CategoryEntity>,
    kindFilter: TransactionKindFilter,
): List<CategoryEntity> = when (kindFilter) {
    TransactionKindFilter.ALL -> categories
    TransactionKindFilter.INCOME -> categories.filter { it.isIncomeCategory }
    TransactionKindFilter.EXPENSE -> categories.filterNot { it.isIncomeCategory }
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
                        maxLines = if (transaction.isSettlementRoundoff) 2 else 1,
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
                    val acc = if (transaction.isSettlementRoundoff || !transaction.affectsWalletBalance || transaction.accountId == 0L) {
                        "Non-cash"
                    } else {
                        accountMap?.get(transaction.accountId)?.name
                            ?: accounts.find { it.id == transaction.accountId }?.name ?: "Account"
                    }
                    Text(
                        text = "$cat · $acc · $dateText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (transaction.isSettlementRoundoff) {
                    Surface(
                        shape = RoundedCornerShape(100),
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            text = "Round-off",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable internal fun ActionIcon(icon: ImageVector, description: String, tint: Color? = null, onClick: () -> Unit) {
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

internal fun displayMonth(ym: YearMonth): String = "${ym.month.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())} ${ym.year}"
internal fun displayMonth(ymString: String): String = runCatching { displayMonth(YearMonth.parse(ymString)) }.getOrDefault(ymString)
internal fun formatDate(epochDay: Long): String = formatEpochDate(epochDay)
