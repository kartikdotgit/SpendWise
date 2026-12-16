package com.spendtrack.app.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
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
import com.spendtrack.app.ui.spending.SpendingFilterState
import com.spendtrack.app.ui.spending.SpendingKindMode
import com.spendtrack.app.ui.spending.SpendingPeriodFilter
import com.spendtrack.app.ui.spending.TransactionDateFilter
import com.spendtrack.app.ui.spending.TransactionKindFilter
import com.spendtrack.app.ui.spending.TransactionAmountRange
import com.spendtrack.app.ui.spending.CustomDateRangeDialog
import com.spendtrack.app.ui.spending.MonthSelectorDialog
import com.spendtrack.app.ui.spending.deriveSpendingPresentation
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.activity.compose.BackHandler
import android.net.Uri
import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.LegacySettlementFallbackResolver
import com.spendtrack.app.ui.transactions.AddTransactionScreen
import com.spendtrack.app.ui.fd.FixedDepositsScreen
import com.spendtrack.app.ui.recurring.RecurringTransactionsScreen
import com.spendtrack.app.ui.theme.AppNavBarStyle
import com.spendtrack.app.ui.theme.AppThemeMode
import com.spendtrack.app.ui.theme.SpendTrackTheme
import com.spendtrack.app.ui.theme.SpendTrackThemeTokens
import com.spendtrack.app.ui.theme.ThemePreferences
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.charts.AnalyticsScreen
import com.spendtrack.app.ui.charts.CategorySplitSide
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
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import com.spendtrack.app.ui.dashboard.NetWorthBreakdownScreen
import com.spendtrack.app.ui.dashboard.NetWorthCalculator
import com.spendtrack.app.ui.dashboard.SavingsCalculator
import com.spendtrack.app.ui.dashboard.TopBudgetsCalculator
import com.spendtrack.app.ui.dashboard.TopBudgetCategoryCard
import com.spendtrack.app.ui.dashboard.TopBudgetCategoriesEmptyCard
import com.spendtrack.app.domain.PersonLedgerSummary
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.domain.SettlementTransactionMatcher
import com.spendtrack.app.domain.money
import com.spendtrack.app.notifications.AllowlistedApps
import com.spendtrack.app.notifications.DraftNotificationHelper
import com.spendtrack.app.notifications.NotificationAutoDraftPreferences
import com.spendtrack.app.notifications.island.LiveUpdateNotificationHelper
import com.spendtrack.app.ui.notifications.NotificationAutoDraftSettingsScreen
import com.spendtrack.app.ui.notifications.PendingDraftsBanner
import com.spendtrack.app.ui.notifications.TestParserSandboxScreen
import com.spendtrack.app.ui.notifications.TransactionDraftsScreen
import com.spendtrack.app.ui.notifications.draftRequiresEditorBeforeApproval
import com.spendtrack.app.ui.components.ExpressiveCountBadge
import com.spendtrack.app.ui.components.ExpressiveSettingsGroupCard
import com.spendtrack.app.ui.components.ExpressiveSettingsRow
import com.spendtrack.app.ui.components.ExpressiveSettingsSectionHeader
import com.spendtrack.app.ui.components.expressiveSegmentShape
import com.spendtrack.app.ui.auth.AuthNavigationEvent
import com.spendtrack.app.ui.auth.AuthViewModel
import com.spendtrack.app.ui.auth.EmailOtpScreen
import com.spendtrack.app.ui.auth.LoginScreen
import com.spendtrack.app.ui.auth.SignUpScreen
import com.spendtrack.app.ui.profile.ProfileScreen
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
import com.spendtrack.app.ui.screens.EditAccountScreen
import com.spendtrack.app.ui.screens.EditLoanScreen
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
import com.spendtrack.app.widget.WIDGET_ACTION_ADD_OWED

private enum class Overlay { NONE, PROFILE, AUTH_LOGIN, AUTH_SIGN_UP, AUTH_EMAIL_OTP, TRANSACTION, EDIT_TRANSACTION, ACCOUNTS, EDIT_ACCOUNT, CATEGORIES, BUDGETS, DATA, DATA_HEALTH_AUDIT, REMINDERS, APPEARANCE, ABOUT, ADD_LOAN, EDIT_LOAN, ADD_OWED, CARD_PAYMENT, LOAN_OWED_CHOOSER, FIXED_DEPOSITS, RECURRING_TRANSACTIONS, IMPORT_STATEMENT, SHARED_EXPENSES, PERSON_LEDGER_DETAIL, NET_WORTH_BREAKDOWN, TRANSACTION_DRAFTS, EDIT_DRAFT, NOTIFICATION_AUTO_DRAFT, TEST_PARSER_SANDBOX }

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
    onCreateBackup: () -> Unit = {},
    selectedStatementUris: List<Uri> = emptyList(),
    onStatementUrisConsumed: () -> Unit = {},
    onPickStatementFiles: () -> Unit = {},
    widgetAction: String? = null,
    onWidgetActionConsumed: () -> Unit = {},
    draftDeepLinkDraftId: Long? = null,
    cardPaymentDeepLinkCardId: Long? = null,
    cardPaymentDeepLinkAmountPaise: Long? = null,
    deepLinkNotificationId: Int? = null,
) {
    val context = LocalContext.current
    var themeMode by rememberSaveable { mutableStateOf(ThemePreferences.mode(context)) }
    var trueBlack by rememberSaveable { mutableStateOf(ThemePreferences.isTrueBlackEnabled(context)) }
    var navBarStyle by rememberSaveable { mutableStateOf(ThemePreferences.navBarStyle(context)) }
    var navBarRoutes by rememberSaveable { mutableStateOf(ThemePreferences.navBarDestinationIds(context)) }
    val activeNavDestinations = remember(navBarRoutes) { resolveNavBarDestinations(navBarRoutes) }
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
        initialPage = topLevelIndexForRoute(route, activeNavDestinations) ?: 0,
        pageCount = { activeNavDestinations.size }
    )
    val appCoroutineScope = rememberCoroutineScope()
    val selectTopLevelTab: (String) -> Unit = { targetRoute ->
        val targetIndex = topLevelIndexForRoute(targetRoute, activeNavDestinations)
        if (targetIndex != null) {
            route = targetRoute
            appCoroutineScope.launch {
                if (topLevelPagerState.currentPage != targetIndex || topLevelPagerState.isScrollInProgress) {
                    topLevelPagerState.animateScrollToPage(
                        page = targetIndex,
                        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.90f, stiffness = 600f)
                    )
                }
            }
        } else {
            route = targetRoute
        }
    }
    val jumpToRoute: (String) -> Unit = { targetRoute ->
        route = targetRoute
        val targetIndex = topLevelIndexForRoute(targetRoute, activeNavDestinations)
        if (targetIndex != null) {
            appCoroutineScope.launch {
                topLevelPagerState.scrollToPage(targetIndex)
            }
        }
    }
    val currentRouteState by rememberUpdatedState(route)
    val currentDestinationsState by rememberUpdatedState(activeNavDestinations)
    LaunchedEffect(activeNavDestinations) {
        val currentIdx = topLevelIndexForRoute(currentRouteState, activeNavDestinations)
        if (currentIdx != null && topLevelPagerState.currentPage != currentIdx) {
            topLevelPagerState.scrollToPage(currentIdx)
        }
    }
    LaunchedEffect(topLevelPagerState) {
        snapshotFlow { topLevelPagerState.settledPage to topLevelPagerState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { (settledIndex, isScrolling) ->
                val liveRoute = currentRouteState
                val liveDestinations = currentDestinationsState
                if (!isScrolling && isTopLevelTabRoute(liveRoute, liveDestinations)) {
                    val settledRoute = topLevelRouteForIndex(settledIndex, liveDestinations)
                    if (liveRoute != settledRoute) {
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
    var accountEditReturnOverlay by rememberSaveable { mutableStateOf(Overlay.NONE) }
    var cardPaymentReturnOverlay by rememberSaveable { mutableStateOf(Overlay.NONE) }
    var dataReturnOverlay by rememberSaveable { mutableStateOf(Overlay.NONE) }
    var importReturnOverlay by rememberSaveable { mutableStateOf(Overlay.NONE) }
    var profileReturnOverlay by rememberSaveable { mutableStateOf(Overlay.NONE) }
    var loginReturnOverlay by rememberSaveable { mutableStateOf(Overlay.PROFILE) }
    var signUpReturnOverlay by rememberSaveable { mutableStateOf(Overlay.PROFILE) }
    var otpReturnOverlay by rememberSaveable { mutableStateOf(Overlay.AUTH_SIGN_UP) }
    val authViewModel: AuthViewModel = viewModel(
        factory = remember(context) {
            AuthViewModel.provideFactory(context.applicationContext)
        },
    )
    LaunchedEffect(authViewModel) {
        authViewModel.events.collect { event ->
            when (event) {
                is AuthNavigationEvent.OpenEmailOtp -> {
                    otpReturnOverlay = if (overlay == Overlay.AUTH_LOGIN) Overlay.AUTH_LOGIN else Overlay.AUTH_SIGN_UP
                    overlay = Overlay.AUTH_EMAIL_OTP
                }
                AuthNavigationEvent.ReturnToProfileAfterAuth -> {
                    overlay = Overlay.PROFILE
                }
                is AuthNavigationEvent.ReturnToSignUp -> {
                    authViewModel.prefillSignUpEmail(event.prefilledEmail)
                    overlay = Overlay.AUTH_SIGN_UP
                }
            }
        }
    }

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
            WIDGET_ACTION_ADD_OWED -> {
                overlay = Overlay.ADD_OWED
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
            TopLevelDestination.Spending.route -> {
                jumpToRoute(TopLevelDestination.Spending.route)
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
            DraftNotificationHelper.ACTION_OPEN_FIXED_DEPOSITS -> {
                val clearNotifId = deepLinkNotificationId
                if (clearNotifId != null && clearNotifId > 0) {
                    LiveUpdateNotificationHelper.cancel(context, clearNotifId)
                }
                overlay = Overlay.FIXED_DEPOSITS
                onWidgetActionConsumed()
            }
            DraftNotificationHelper.ACTION_OPEN_RECURRING -> {
                overlay = Overlay.RECURRING_TRANSACTIONS
                onWidgetActionConsumed()
            }
        }
    }
    LaunchedEffect(isAppLocked, widgetAction, cardPaymentDeepLinkCardId, cardPaymentDeepLinkAmountPaise) {
        if (isAppLocked) return@LaunchedEffect
        if (widgetAction == DraftNotificationHelper.ACTION_PAY_CARD) {
            val targetCardId = cardPaymentDeepLinkCardId
            if (targetCardId != null && targetCardId > 0L) {
                selectedCardPaymentCardId = targetCardId
                selectedCardPaymentAmount = cardPaymentDeepLinkAmountPaise
                cardPaymentReturnOverlay = Overlay.NONE
                overlay = Overlay.CARD_PAYMENT
            }
            onWidgetActionConsumed()
        }
    }
    var editingTransactionId by rememberSaveable { mutableLongStateOf(0L) }
    var editingAccountId by rememberSaveable { mutableLongStateOf(0L) }
    var editingLoanId by rememberSaveable { mutableLongStateOf(0L) }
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
    val dashboardUiState by dashboardViewModel.uiState.collectAsStateWithLifecycle()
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
    var fdFormOpen by remember { mutableStateOf(false) }
    var importFlowActive by remember { mutableStateOf(false) }
    var spendingQuery by rememberSaveable { mutableStateOf("") }
    var spendingCategoryFilter by rememberSaveable { mutableStateOf<Long?>(null) }
    var spendingAccountFiltersRaw by rememberSaveable { mutableStateOf("") }
    var spendingKindModeStr by rememberSaveable { mutableStateOf(SpendingKindMode.EXPENSE.name) }
    var spendingLastChartSideStr by rememberSaveable { mutableStateOf(CategorySplitSide.EXPENSES.name) }
    var spendingMinimumPaise by rememberSaveable { mutableStateOf<Long?>(null) }
    var spendingMaximumPaise by rememberSaveable { mutableStateOf<Long?>(null) }
    var spendingPeriodStr by rememberSaveable { mutableStateOf(SpendingPeriodFilter.default().toPersistedString()) }
    var spendingIncludeRoundOffs by rememberSaveable { mutableStateOf(true) }

    val spendingAccountIds = remember(spendingAccountFiltersRaw) {
        spendingAccountFiltersRaw.split(",")
            .mapNotNull { it.trim().takeIf(String::isNotEmpty)?.toLongOrNull() }
            .toSet()
    }
    val updateSpendingAccountIds: (Set<Long>) -> Unit = { ids ->
        spendingAccountFiltersRaw = ids.sorted().joinToString(",")
    }
    val currentSpendingKindMode = SpendingKindMode.fromPersistedString(spendingKindModeStr)
    val currentSpendingChartSide = runCatching { CategorySplitSide.valueOf(spendingLastChartSideStr) }
        .getOrDefault(CategorySplitSide.EXPENSES)
    val currentSpendingPeriod = SpendingPeriodFilter.fromPersistedString(spendingPeriodStr)

    var floatingControlsHeightPx by remember(navBarStyle) { mutableIntStateOf(0) }
    val measuredControlsHeight = with(LocalDensity.current) { floatingControlsHeightPx.toDp() }
    val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val minFloatingControlsHeight = 68.dp + 18.dp + navBarsBottom
    val floatingControlsHeight = maxOf(measuredControlsHeight, minFloatingControlsHeight)
    val floatingBottomContentPadding = floatingControlsHeight + 24.dp
    val accountsSnapshot by viewModel.accounts.collectAsStateWithLifecycle()
    val accounts = accountsSnapshot.orEmpty()
    LaunchedEffect(accountsSnapshot, defaultAccountId) {
        val currentDefaultId = defaultAccountId
        if (currentDefaultId != null && accountsSnapshot != null && accounts.none { it.id == currentDefaultId }) {
            selectDefaultAccount(null)
        }
    }
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val transactionsSnapshot by viewModel.transactions.collectAsStateWithLifecycle()
    val transactionsReadError by viewModel.transactionsReadError.collectAsStateWithLifecycle()
    val transactions = transactionsSnapshot.orEmpty()
    val isSpendingLoading = transactionsSnapshot == null && transactionsReadError == null
    val loansSnapshot by viewModel.loans.collectAsStateWithLifecycle()
    val loans = loansSnapshot.orEmpty()
    val owedSnapshot by viewModel.owed.collectAsStateWithLifecycle()
    val owed = owedSnapshot.orEmpty()
    val settlementAllocationsSnapshot by viewModel.settlementAllocations.collectAsStateWithLifecycle()
    val settlementAllocations = settlementAllocationsSnapshot.orEmpty()
    val budgets by viewModel.budgets.collectAsStateWithLifecycle()
    val fixedDeposits by viewModel.fixedDeposits.collectAsStateWithLifecycle()
    val recurringTransactions by viewModel.recurringTransactions.collectAsStateWithLifecycle()
    val people by viewModel.people.collectAsStateWithLifecycle()
    val activePeople by viewModel.activePeople.collectAsStateWithLifecycle()
    val pendingDraftsState by viewModel.pendingDraftsState.collectAsStateWithLifecycle()
    val pendingDraftsLoaded = pendingDraftsState != null
    val pendingDrafts = pendingDraftsState.orEmpty()
    val pendingDraftCount by viewModel.pendingDraftCount.collectAsStateWithLifecycle()
    val mutedSenderRules by viewModel.mutedSenderRules.collectAsStateWithLifecycle()
    val merchantRules by viewModel.merchantRules.collectAsStateWithLifecycle()
    val recentListenerEvents by viewModel.recentListenerEvents.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(errorMessage) {
        errorMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearError()
        }
    }
    BackHandler(enabled = !isAppLocked && (overlay != Overlay.NONE || route != "home")) {
        when {
            overlay == Overlay.AUTH_EMAIL_OTP -> {
                authViewModel.exitAuthFlow()
                overlay = otpReturnOverlay
            }
            overlay == Overlay.AUTH_SIGN_UP -> {
                authViewModel.exitAuthFlow()
                overlay = signUpReturnOverlay
            }
            overlay == Overlay.AUTH_LOGIN -> {
                authViewModel.exitAuthFlow()
                overlay = loginReturnOverlay
            }
            overlay == Overlay.PROFILE -> overlay = profileReturnOverlay
            overlay == Overlay.TEST_PARSER_SANDBOX -> overlay = Overlay.NOTIFICATION_AUTO_DRAFT
            overlay == Overlay.NOTIFICATION_AUTO_DRAFT -> overlay = autoDraftReturnOverlay
            overlay == Overlay.DATA -> overlay = dataReturnOverlay
            overlay == Overlay.IMPORT_STATEMENT -> overlay = importReturnOverlay
            overlay == Overlay.EDIT_DRAFT -> {
                editingDraftLinkPersonId = null
                editingDraftHasExplicitLinkChoice = false
                overlay = draftEditReturnOverlay
            }
            overlay == Overlay.CARD_PAYMENT -> {
                selectedCardPaymentCardId = null
                selectedCardPaymentAmount = null
                overlay = cardPaymentReturnOverlay
                cardPaymentReturnOverlay = Overlay.NONE
            }
            overlay == Overlay.EDIT_ACCOUNT -> overlay = accountEditReturnOverlay
            overlay != Overlay.NONE -> overlay = Overlay.NONE
            route == "settings" -> {
                val target = resolveSafeBackTarget(previousRoute, activeNavDestinations)
                jumpToRoute(target)
            }
            route != "home" -> {
                if (isTopLevelTabRoute(route, activeNavDestinations)) selectTopLevelTab("home") else jumpToRoute("home")
            }
        }
    }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(isAppLocked) {
        if (isAppLocked) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }
    SpendTrackTheme(darkTheme = darkTheme, trueBlack = trueBlack) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(
                Modifier.fillMaxSize().layout { measurable, constraints ->
                    val content = measurable.measure(constraints)
                    layout(content.width, content.height) {
                        // Keep form state composed while removing the locked content from layout.
                        if (!isAppLocked) content.placeRelative(0, 0)
                    }
                }
            ) {
            val activeOwedParticipants = remember(activePeople) { activePeople.map { it.name } }
            val effectiveOverlay = if (overlay == Overlay.LOAN_OWED_CHOOSER) Overlay.NONE else overlay
            AnimatedContent(
                targetState = effectiveOverlay,
                transitionSpec = {
                    SpendTrackMotion.overlayTransition(
                        fromOverlayName = initialState.name,
                        toOverlayName = targetState.name,
                        reducedMotion = reducedMotion,
                    )
                },
                label = "OverlayTransition",
            ) { currentOverlay ->
                when (currentOverlay) {
                    Overlay.PROFILE -> ProfileScreen(
                        onBack = { overlay = profileReturnOverlay },
                        onOpenLogin = {
                            loginReturnOverlay = Overlay.PROFILE
                            overlay = Overlay.AUTH_LOGIN
                        },
                        onOpenSignUp = {
                            signUpReturnOverlay = Overlay.PROFILE
                            overlay = Overlay.AUTH_SIGN_UP
                        },
                    )
                    Overlay.AUTH_LOGIN -> LoginScreen(
                        viewModel = authViewModel,
                        onBack = {
                            authViewModel.exitAuthFlow()
                            overlay = loginReturnOverlay
                        },
                        onNavigateToSignUp = {
                            authViewModel.exitAuthFlow()
                            signUpReturnOverlay = loginReturnOverlay
                            overlay = Overlay.AUTH_SIGN_UP
                        },
                        onContinueOffline = {
                            authViewModel.exitAuthFlow()
                            overlay = Overlay.NONE
                        },
                    )
                    Overlay.AUTH_SIGN_UP -> SignUpScreen(
                        viewModel = authViewModel,
                        onBack = {
                            authViewModel.exitAuthFlow()
                            overlay = signUpReturnOverlay
                        },
                        onNavigateToLogin = {
                            authViewModel.exitAuthFlow()
                            loginReturnOverlay = signUpReturnOverlay
                            overlay = Overlay.AUTH_LOGIN
                        },
                    )
                    Overlay.AUTH_EMAIL_OTP -> EmailOtpScreen(
                        viewModel = authViewModel,
                        onBack = {
                            authViewModel.exitAuthFlow()
                            overlay = otpReturnOverlay
                        },
                    )
                    Overlay.TRANSACTION -> key(transactionInitialType) {
                        AddTransactionScreen(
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
                    }
                    Overlay.EDIT_TRANSACTION -> {
                        val transaction = transactions.find { it.id == editingTransactionId }
                        if (transaction == null && transactionsSnapshot != null) {
                            LaunchedEffect(editingTransactionId) {
                                if (overlay == Overlay.EDIT_TRANSACTION) overlay = Overlay.NONE
                            }
                        }
                        if (transaction != null) {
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
                                onSaveEditWithRecurring = { editedTx, schedule ->
                                    viewModel.updateTransactionAndAddRecurring(editedTx, schedule)
                                    overlay = Overlay.NONE
                                },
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
                    }
                    Overlay.ACCOUNTS -> AccountsScreen(
                        accounts = accounts,
                        defaultAccountId = defaultAccountId,
                        onBack = { overlay = Overlay.NONE },
                        onAdd = { name, card, opening, lastFour, limit, cycle, due, minBal, isSliceAtom, parentAccountId ->
                            viewModel.addAccount(
                                name = name,
                                card = card,
                                opening = opening,
                                maskedNumber = lastFour,
                                creditLimit = limit,
                                statementCycle = cycle,
                                dueDay = due,
                                minimumBalance = minBal,
                                isSliceAtom = isSliceAtom,
                                parentAccountId = parentAccountId,
                            )
                        },
                        onEditAccount = { account ->
                            editingAccountId = account.id
                            accountEditReturnOverlay = Overlay.ACCOUNTS
                            overlay = Overlay.EDIT_ACCOUNT
                        },
                        onPayCard = { card ->
                            selectedCardPaymentCardId = card.id
                            selectedCardPaymentAmount = null
                            cardPaymentReturnOverlay = Overlay.ACCOUNTS
                            overlay = Overlay.CARD_PAYMENT
                        },
                    )
                    Overlay.EDIT_ACCOUNT -> {
                        val targetAccount = accounts.find { it.id == editingAccountId }
                        if (targetAccount != null) {
                            EditAccountScreen(
                                account = targetAccount,
                                accounts = accounts,
                                isDefaultAccount = defaultAccountId == targetAccount.id,
                                onSetDefaultAccount = { shouldBeDefault ->
                                    if (shouldBeDefault) {
                                        selectDefaultAccount(targetAccount.id)
                                    } else if (defaultAccountId == targetAccount.id) {
                                        selectDefaultAccount(null)
                                    }
                                },
                                onBack = { overlay = accountEditReturnOverlay },
                                onSave = { updated ->
                                    viewModel.updateAccount(updated)
                                    overlay = accountEditReturnOverlay
                                },
                                onDelete = {
                                    viewModel.deleteAccount(targetAccount) { deleted ->
                                        if (deleted) {
                                            overlay = accountEditReturnOverlay
                                        }
                                    }
                                },
                                onPayCard = { card ->
                                    selectedCardPaymentCardId = card.id
                                    selectedCardPaymentAmount = null
                                    cardPaymentReturnOverlay = Overlay.EDIT_ACCOUNT
                                    overlay = Overlay.CARD_PAYMENT
                                },
                                onPreviewBackfillInterest = viewModel::previewMissingDailyInterest,
                                onApplyBackfillInterest = viewModel::recalculateAndBackfillInterest,
                            )
                        } else if (accountsSnapshot != null) {
                            LaunchedEffect(editingAccountId) {
                                if (overlay == Overlay.EDIT_ACCOUNT) overlay = accountEditReturnOverlay
                            }
                        }
                    }
                    Overlay.CATEGORIES -> CategoriesScreen(categories, onBack = { overlay = Overlay.NONE }, onAdd = { name, inc, rec -> viewModel.addCategory(name, inc, recordAsIncome = rec) }, onUpdate = viewModel::updateCategory, onDelete = viewModel::deleteCategory)
                    Overlay.BUDGETS -> BudgetsScreen(budgets, categories, transactions, onBack = { overlay = Overlay.NONE }, onSave = viewModel::saveBudget, onDelete = viewModel::deleteBudget, ensureMonth = viewModel::ensureBudgetMonth)
                    Overlay.DATA -> DataScreen(
                        viewModel = viewModel,
                        restoreBackupUri = restoreBackupUri,
                        onRestoreBackupUriConsumed = onRestoreBackupUriConsumed,
                        onPickRestoreBackup = onPickRestoreBackup,
                        onCreateBackup = onCreateBackup,
                        onBack = { overlay = dataReturnOverlay },
                        onImportStatement = {
                            importReturnOverlay = Overlay.DATA
                            overlay = Overlay.IMPORT_STATEMENT
                        },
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
                        navBarStyle = navBarStyle,
                        navBarRoutes = navBarRoutes,
                        onThemeModeChange = { themeMode = it; ThemePreferences.setMode(context, it) },
                        onTrueBlackChange = { trueBlack = it; ThemePreferences.setTrueBlackEnabled(context, it) },
                        onNavBarStyleChange = { navBarStyle = it; ThemePreferences.setNavBarStyle(context, it) },
                        onNavBarRoutesChange = { updatedRoutes ->
                            val sanitized = sanitizeNavBarDestinationRoutes(updatedRoutes)
                            navBarRoutes = sanitized
                            ThemePreferences.setNavBarDestinationIds(context, sanitized)
                        },
                        onBack = { overlay = Overlay.NONE }
                    )
                    Overlay.ABOUT -> AboutScreen(onBack = { overlay = Overlay.NONE })
                    Overlay.ADD_LOAN -> AddLoanScreen(onBack = { overlay = Overlay.NONE }, onSave = { viewModel.addLoan(it); overlay = Overlay.NONE })
                    Overlay.EDIT_LOAN -> {
                        val targetLoan = loans.find { it.id == editingLoanId }
                        if (targetLoan != null) {
                            EditLoanScreen(
                                loan = targetLoan,
                                onBack = { overlay = Overlay.NONE },
                                onSave = { updated ->
                                    viewModel.updateLoanDetails(updated)
                                    overlay = Overlay.NONE
                                },
                                onDelete = {
                                    viewModel.deleteLoan(targetLoan)
                                    overlay = Overlay.NONE
                                }
                            )
                        } else if (loansSnapshot != null) {
                            LaunchedEffect(editingLoanId) {
                                if (overlay == Overlay.EDIT_LOAN) overlay = Overlay.NONE
                            }
                        }
                    }
                    Overlay.ADD_OWED -> AddOwedScreen(people = activePeople, onBack = { overlay = Overlay.NONE }, onSave = { viewModel.addOwed(it); overlay = Overlay.NONE })
                    Overlay.CARD_PAYMENT -> CardPaymentScreen(
                        accounts = accounts,
                        transactions = transactions,
                        initialCardId = selectedCardPaymentCardId,
                        initialAmountPaise = selectedCardPaymentAmount,
                        onBack = {
                            selectedCardPaymentCardId = null
                            selectedCardPaymentAmount = null
                            overlay = cardPaymentReturnOverlay
                            cardPaymentReturnOverlay = Overlay.NONE
                        },
                        onPay = { cardId, sourceId, amount ->
                            viewModel.payCard(cardId, sourceId, amount, LocalDate.now().toEpochDay())
                            selectedCardPaymentCardId = null
                            selectedCardPaymentAmount = null
                            overlay = cardPaymentReturnOverlay
                            cardPaymentReturnOverlay = Overlay.NONE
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
                        val importViewModel = rememberSpendWiseImportViewModel(context)
                        com.spendtrack.app.importer.ui.ImportScreen(
                            viewModel = importViewModel,
                            accounts = accounts,
                            categories = categories,
                            existingTransactions = transactions,
                            selectedUris = selectedStatementUris,
                            onSelectedUrisConsumed = onStatementUrisConsumed,
                            onPickFiles = onPickStatementFiles,
                            onBack = { overlay = importReturnOverlay }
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
                                        val activeState = SpendingFilterState(
                                            kindMode = currentSpendingKindMode,
                                            lastChartSide = currentSpendingChartSide,
                                            period = currentSpendingPeriod,
                                            selectedCategoryId = spendingCategoryFilter,
                                            selectedAccountIds = spendingAccountIds,
                                            amountRange = TransactionAmountRange(spendingMinimumPaise, spendingMaximumPaise),
                                            query = spendingQuery,
                                            includeRoundOffs = spendingIncludeRoundOffs,
                                        )
                                        val currentlyVisible = deriveSpendingPresentation(
                                            filterState = activeState,
                                            transactions = transactions,
                                            categories = categories,
                                            accounts = accounts,
                                            isLoading = isSpendingLoading,
                                        ).finalTransactions.any { it.id == txId }
                                        if (!currentlyVisible) {
                                            spendingQuery = ""
                                            spendingCategoryFilter = null
                                            updateSpendingAccountIds(emptySet())
                                            spendingKindModeStr = SpendingKindMode.ALL.name
                                            spendingMinimumPaise = null
                                            spendingMaximumPaise = null
                                            spendingPeriodStr = SpendingPeriodFilter.AllDates.toPersistedString()
                                            spendingIncludeRoundOffs = true
                                        }
                                        focusedTransactionId = txId
                                        overlay = Overlay.NONE
                                        jumpToRoute("spending")
                                    }
                                }
                            )
                        } else if (owedSnapshot != null && settlementAllocationsSnapshot != null) {
                            LaunchedEffect(selectedLedgerPersonKey) {
                                if (overlay == Overlay.PERSON_LEDGER_DETAIL) overlay = Overlay.NONE
                            }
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
                            if (target != null && draftRequiresEditorBeforeApproval(target, accounts)) {
                                editingDraftId = target.id
                                editingDraftLinkPersonId = if (target.type == TransactionType.TRANSFER) null else linkPersonId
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
                                draft.matchedAccountId
                                    ?.takeIf { id -> accounts.any { it.id == id && !it.isSliceAtom } }
                                    ?: defaultAccountId?.takeIf { id -> accounts.any { it.id == id && !it.isSliceAtom } }
                                    ?: accounts.firstOrNull { !it.isCreditCard && !it.isSliceAtom }?.id
                                    ?: accounts.firstOrNull { !it.isSliceAtom }?.id
                                    ?: 0L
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
                            LaunchedEffect(editingDraftId, pendingDraftsLoaded) {
                                if (overlay == Overlay.EDIT_DRAFT) overlay = draftEditReturnOverlay
                            }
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
                    else -> {
                        val haptics = rememberSpendTrackHaptics()
                        val isCurrentRoutePinnedTab = isTopLevelTabRoute(route, activeNavDestinations)
                        val isSubFlowActive = fdFormOpen || importFlowActive
                        val showBottomNav = isCurrentRoutePinnedTab && overlay == Overlay.NONE && !isSubFlowActive
                        val activePagerRoute = if (isCurrentRoutePinnedTab) {
                            topLevelRouteForIndex(topLevelPagerState.currentPage, activeNavDestinations)
                        } else {
                            route
                        }
                        val showMaterialFab = showBottomNav &&
                            navBarStyle == AppNavBarStyle.MATERIAL &&
                            activePagerRoute != TopLevelDestination.Settings.route
                        val showFloatingFab = activePagerRoute != TopLevelDestination.Settings.route
                        val openAddAction = {
                            transactionInitialType = TransactionType.EXPENSE
                            overlay = if (activePagerRoute == TopLevelDestination.LoansOwed.route) {
                                Overlay.LOAN_OWED_CHOOSER
                            } else {
                                Overlay.TRANSACTION
                            }
                        }
                        val openSettingsFromRoute: (String) -> Unit = { sourceRoute ->
                            previousRoute = sourceRoute
                            overlay = Overlay.NONE
                            jumpToRoute(TopLevelDestination.Settings.route)
                        }
                        Scaffold(
                            modifier = Modifier.fillMaxSize(),
                            containerColor = MaterialTheme.colorScheme.background,
                            contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
                            bottomBar = {
                                AnimatedVisibility(
                                    visible = showBottomNav && navBarStyle == AppNavBarStyle.MATERIAL,
                                    enter = SpendTrackMotion.chromeEnter(reducedMotion),
                                    exit = SpendTrackMotion.chromeExit(reducedMotion),
                                ) {
                                    MaterialNavigationBar(
                                        destinations = activeNavDestinations,
                                        route = activePagerRoute,
                                        pagerState = topLevelPagerState,
                                        pendingDraftCount = pendingDraftCount,
                                        isTrueBlack = darkTheme && trueBlack,
                                        onSelect = selectTopLevelTab,
                                    )
                                }
                            },
                            floatingActionButton = {
                                AnimatedVisibility(
                                    visible = showMaterialFab,
                                    enter = SpendTrackMotion.fabEnter(reducedMotion),
                                    exit = SpendTrackMotion.fabExit(reducedMotion),
                                ) {
                                    val (fabLabel, fabDesc) = if (activePagerRoute == TopLevelDestination.LoansOwed.route) {
                                        "New entry" to "Add Loan or Owed Entry"
                                    } else {
                                        "Add" to "Add Transaction"
                                    }
                                    val fabInteractionSource = remember { MutableInteractionSource() }
                                    ExtendedFloatingActionButton(
                                        text = { Text(fabLabel, maxLines = 1, softWrap = false) },
                                        icon = { Icon(Icons.Default.Add, contentDescription = fabDesc) },
                                        onClick = {
                                            haptics.click()
                                            openAddAction()
                                        },
                                        interactionSource = fabInteractionSource,
                                        shape = RoundedCornerShape(16.dp),
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.pressScale(fabInteractionSource, targetScale = SpendTrackMotion.ScaleIcon),
                                    )
                                }
                            },
                            floatingActionButtonPosition = FabPosition.End,
                            snackbarHost = {
                                if (navBarStyle == AppNavBarStyle.MATERIAL) {
                                    SnackbarHost(hostState = snackbarHostState)
                                }
                            },
                        ) { innerPadding ->
                            val activeBottomContentPadding = when {
                                !showBottomNav -> innerPadding.calculateBottomPadding() + 24.dp
                                navBarStyle == AppNavBarStyle.MATERIAL ->
                                    innerPadding.calculateBottomPadding() + if (showMaterialFab) 76.dp else 16.dp
                                else -> floatingBottomContentPadding
                            }
                            val nonTabBottomPadding = innerPadding.calculateBottomPadding() + 24.dp
                            val topOnlyInsets = PaddingValues(top = innerPadding.calculateTopPadding())
                            val consumeFullInnerInsets = showBottomNav && navBarStyle == AppNavBarStyle.MATERIAL
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(topOnlyInsets)
                                    .consumeWindowInsets(if (consumeFullInnerInsets) innerPadding else topOnlyInsets)
                            ) {
                                val transitionRoute = if (isCurrentRoutePinnedTab) TOP_LEVEL_PAGER_ROUTE else route
                                val orderedRoutes = remember(activeNavDestinations) { activeNavDestinations.map { it.route } }
                                val spendingContent: @Composable (Dp) -> Unit = { bottomPadding ->
                                    val currentAmountRange = TransactionAmountRange(spendingMinimumPaise, spendingMaximumPaise)
                                    val compatDateFilter = currentSpendingPeriod.toTransactionDateFilter()
                                    val compatKindFilter = currentSpendingKindMode.toLegacyKindFilter()
                                    Spending(
                                        transactions = transactions,
                                        categories = categories,
                                        accounts = accounts,
                                        owed = owed,
                                        settlementAllocations = settlementAllocations,
                                        people = people,
                                        remove = { txId, deleteGroup -> viewModel.deleteTransaction(txId, deleteGroup) },
                                        bottomContentPadding = bottomPadding,
                                        listState = spendingListState,
                                        query = spendingQuery,
                                        onQueryChange = { spendingQuery = it },
                                        categoryFilter = spendingCategoryFilter,
                                        onCategoryFilterChange = { spendingCategoryFilter = it },
                                        accountFilter = spendingAccountIds.firstOrNull(),
                                        onAccountFilterChange = { accId ->
                                            updateSpendingAccountIds(accId?.let(::setOf).orEmpty())
                                        },
                                        kindFilter = compatKindFilter,
                                        onKindFilterChange = { newKind ->
                                            spendingKindModeStr = when (newKind) {
                                                TransactionKindFilter.EXPENSE -> SpendingKindMode.EXPENSE.name
                                                TransactionKindFilter.INCOME -> SpendingKindMode.INCOME.name
                                                TransactionKindFilter.ALL -> SpendingKindMode.ALL.name
                                            }
                                        },
                                        amountRange = currentAmountRange,
                                        onAmountRangeChange = {
                                            spendingMinimumPaise = it.minimumPaise
                                            spendingMaximumPaise = it.maximumPaise
                                        },
                                        dateFilter = compatDateFilter,
                                        onDateFilterChange = { newFilter ->
                                            spendingPeriodStr = SpendingPeriodFilter.fromTransactionDateFilter(newFilter).toPersistedString()
                                        },
                                        onEdit = { editingTransactionId = it.id; overlay = Overlay.EDIT_TRANSACTION },
                                        onSettings = { openSettingsFromRoute(TopLevelDestination.Spending.route) },
                                        focusedTransactionId = focusedTransactionId,
                                        onFocusedTransactionConsumed = { focusedTransactionId = null },
                                        pendingDraftCount = pendingDraftCount,
                                        onOpenDrafts = {
                                            if (isTopLevelTabRoute(TopLevelDestination.Drafts.route, activeNavDestinations)) {
                                                selectTopLevelTab(TopLevelDestination.Drafts.route)
                                            } else {
                                                overlay = Overlay.TRANSACTION_DRAFTS
                                            }
                                        },
                                        onModalVisibilityChange = { spendingModalOpen = it },
                                        accountFilters = spendingAccountIds,
                                        onAccountFiltersChange = updateSpendingAccountIds,
                                        kindModeOverride = currentSpendingKindMode,
                                        onKindModeOverrideChange = { newMode ->
                                            spendingKindModeStr = newMode.name
                                            newMode.primaryChartSide?.let { side ->
                                                spendingLastChartSideStr = side.name
                                            }
                                        },
                                        lastChartSideOverride = currentSpendingChartSide,
                                        onLastChartSideChange = { side -> spendingLastChartSideStr = side.name },
                                        periodFilterOverride = currentSpendingPeriod,
                                        onPeriodFilterOverrideChange = { nextPeriod ->
                                            spendingPeriodStr = nextPeriod.toPersistedString()
                                        },
                                        includeRoundOffsOverride = spendingIncludeRoundOffs,
                                        onIncludeRoundOffsChange = { spendingIncludeRoundOffs = it },
                                        isLoading = isSpendingLoading,
                                        dataReadErrorMessage = transactionsReadError,
                                    )
                                }
                                AnimatedContent(
                                    targetState = transitionRoute,
                                    transitionSpec = {
                                        SpendTrackMotion.routeTransition(initialState, targetState, reducedMotion, orderedRoutes)
                                            .using(SizeTransform(clip = false))
                                    },
                                    label = "RouteTransition",
                                ) { currentRoute ->
                                    when (currentRoute) {
                                        TOP_LEVEL_PAGER_ROUTE -> {
                                            val canSwipeTabs = !isAppLocked &&
                                                overlay == Overlay.NONE &&
                                                isCurrentRoutePinnedTab &&
                                                !dashboardModalOpen &&
                                                !spendingModalOpen &&
                                                !ledgerModalOpen &&
                                                !isSubFlowActive
                                            HorizontalPager(
                                                state = topLevelPagerState,
                                                modifier = Modifier.fillMaxSize(),
                                                beyondViewportPageCount = 1,
                                                userScrollEnabled = canSwipeTabs,
                                            ) { page ->
                                                val pageDestination = activeNavDestinations.getOrElse(page) { TopLevelDestination.Home }
                                                when (pageDestination.route) {
                                                    TopLevelDestination.Home.route -> Dashboard(
                                                        uiState = dashboardUiState,
                                                        bottomContentPadding = activeBottomContentPadding,
                                                        listState = dashboardListState,
                                                        onMonthSelected = { newMonth ->
                                                            dashboardMonthStr = newMonth.toString()
                                                            dashboardViewModel.selectMonth(newMonth)
                                                        },
                                                        onOpenNetWorthBreakdown = { overlay = Overlay.NET_WORTH_BREAKDOWN },
                                                        onPayCard = { bill ->
                                                            selectedCardPaymentCardId = bill.card.id
                                                            selectedCardPaymentAmount = bill.statementAmountPaise
                                                            cardPaymentReturnOverlay = Overlay.NONE
                                                            overlay = Overlay.CARD_PAYMENT
                                                        },
                                                        onSettings = { openSettingsFromRoute(TopLevelDestination.Home.route) },
                                                        onOpenDrafts = {
                                                            if (isTopLevelTabRoute(TopLevelDestination.Drafts.route, activeNavDestinations)) {
                                                                selectTopLevelTab(TopLevelDestination.Drafts.route)
                                                            } else {
                                                                overlay = Overlay.TRANSACTION_DRAFTS
                                                            }
                                                        },
                                                        onModalVisibilityChange = { dashboardModalOpen = it }
                                                    )
                                                    TopLevelDestination.Spending.route -> spendingContent(activeBottomContentPadding)
                                                    TopLevelDestination.LoansOwed.route -> LoansOwed(
                                                        loans = loans,
                                                        owed = owed,
                                                        settlementAllocations = settlementAllocations,
                                                        accounts = accounts,
                                                        transactions = transactions,
                                                        bottomContentPadding = activeBottomContentPadding,
                                                        listState = ledgerListState,
                                                        onEditLoan = { loan ->
                                                            editingLoanId = loan.id
                                                            overlay = Overlay.EDIT_LOAN
                                                        },
                                                        onRepayLoan = { loanId, accId, amount -> viewModel.repayLoan(loanId, accId, amount) },
                                                        onOpenPersonLedger = { personKey ->
                                                            selectedLedgerPersonKey = personKey
                                                            overlay = Overlay.PERSON_LEDGER_DETAIL
                                                        },
                                                        onSquareOffPerson = viewModel::squareOffPerson,
                                                        onSettings = { openSettingsFromRoute(TopLevelDestination.LoansOwed.route) },
                                                        onModalVisibilityChange = { ledgerModalOpen = it }
                                                    )
                                                    TopLevelDestination.Accounts.route -> AccountsScreen(
                                                        accounts = accounts,
                                                        bottomContentPadding = activeBottomContentPadding,
                                                        defaultAccountId = defaultAccountId,
                                                        onBack = { selectTopLevelTab(TopLevelDestination.Home.route) },
                                                        onAdd = { name, card, opening, lastFour, limit, cycle, due, minBal, isSliceAtom, parentAccountId ->
                                                            viewModel.addAccount(
                                                                name = name,
                                                                card = card,
                                                                opening = opening,
                                                                maskedNumber = lastFour,
                                                                creditLimit = limit,
                                                                statementCycle = cycle,
                                                                dueDay = due,
                                                                minimumBalance = minBal,
                                                                isSliceAtom = isSliceAtom,
                                                                parentAccountId = parentAccountId,
                                                            )
                                                        },
                                                        onEditAccount = { account ->
                                                            editingAccountId = account.id
                                                            accountEditReturnOverlay = Overlay.NONE
                                                            overlay = Overlay.EDIT_ACCOUNT
                                                        },
                                                        onPayCard = { card ->
                                                            selectedCardPaymentCardId = card.id
                                                            selectedCardPaymentAmount = null
                                                            cardPaymentReturnOverlay = Overlay.NONE
                                                            overlay = Overlay.CARD_PAYMENT
                                                        },
                                                        onSettings = { openSettingsFromRoute(TopLevelDestination.Accounts.route) }
                                                    )
                                                    TopLevelDestination.Budgets.route -> BudgetsScreen(
                                                        budgets = budgets,
                                                        categories = categories,
                                                        transactions = transactions,
                                                        onBack = { selectTopLevelTab(TopLevelDestination.Home.route) },
                                                        onSave = viewModel::saveBudget,
                                                        onDelete = viewModel::deleteBudget,
                                                        ensureMonth = viewModel::ensureBudgetMonth,
                                                        bottomContentPadding = activeBottomContentPadding,
                                                        applyStatusBarPadding = false,
                                                        onSettings = { openSettingsFromRoute(TopLevelDestination.Budgets.route) },
                                                    )
                                                    TopLevelDestination.FixedDeposits.route -> FixedDepositsScreen(
                                                        fixedDeposits = fixedDeposits,
                                                        accounts = accounts,
                                                        onBack = { selectTopLevelTab(TopLevelDestination.Home.route) },
                                                        onAdd = { name, accountId, principal, rate, start, maturity, maturityAmount, desc, freq, isExisting ->
                                                            viewModel.addFixedDeposit(name, accountId, principal, rate, start, maturity, maturityAmount, desc, freq, isExisting)
                                                        },
                                                        onUpdate = viewModel::updateFixedDeposit,
                                                        onDelete = viewModel::deleteFixedDeposit,
                                                        onMature = viewModel::matureFixedDeposit,
                                                        bottomContentPadding = activeBottomContentPadding,
                                                        applyStatusBarPadding = false,
                                                        onSettings = { openSettingsFromRoute(TopLevelDestination.FixedDeposits.route) },
                                                        onFormVisibilityChange = { fdFormOpen = it },
                                                    )
                                                    TopLevelDestination.Analytics.route -> AnalyticsScreen(
                                                        transactions = transactions,
                                                        categories = categories,
                                                        bottomContentPadding = activeBottomContentPadding,
                                                        applyStatusBarPadding = false,
                                                        onSettings = { openSettingsFromRoute(TopLevelDestination.Analytics.route) },
                                                        onOpenCategoryInSpending = { categoryId ->
                                                            val matchedCategory = categories.firstOrNull { it.id == categoryId }
                                                            val targetMode = if (matchedCategory?.isIncomeCategory == true) {
                                                                SpendingKindMode.INCOME
                                                            } else {
                                                                SpendingKindMode.EXPENSE
                                                            }
                                                            spendingKindModeStr = targetMode.name
                                                            spendingLastChartSideStr = (targetMode.primaryChartSide ?: CategorySplitSide.EXPENSES).name
                                                            spendingCategoryFilter = categoryId
                                                            val hasMatchInCurrentPeriod = deriveSpendingPresentation(
                                                                filterState = SpendingFilterState(
                                                                    kindMode = targetMode,
                                                                    lastChartSide = targetMode.primaryChartSide ?: CategorySplitSide.EXPENSES,
                                                                    period = currentSpendingPeriod,
                                                                    selectedCategoryId = categoryId,
                                                                    selectedAccountIds = spendingAccountIds,
                                                                    amountRange = TransactionAmountRange(spendingMinimumPaise, spendingMaximumPaise),
                                                                    query = spendingQuery,
                                                                    includeRoundOffs = spendingIncludeRoundOffs,
                                                                ),
                                                                transactions = transactions,
                                                                categories = categories,
                                                                accounts = accounts,
                                                            ).resolvedCategoryId == categoryId
                                                            if (!hasMatchInCurrentPeriod) {
                                                                spendingPeriodStr = SpendingPeriodFilter.AllDates.toPersistedString()
                                                            }
                                                            if (isTopLevelTabRoute(TopLevelDestination.Spending.route, activeNavDestinations)) {
                                                                selectTopLevelTab(TopLevelDestination.Spending.route)
                                                            } else {
                                                                jumpToRoute(TopLevelDestination.Spending.route)
                                                            }
                                                        }
                                                    )
                                                    TopLevelDestination.Recurring.route -> RecurringTransactionsScreen(
                                                        recurringTransactions = recurringTransactions,
                                                        accounts = accounts,
                                                        categories = categories,
                                                        onBack = { selectTopLevelTab(TopLevelDestination.Home.route) },
                                                        onAddNew = { transactionInitialType = TransactionType.EXPENSE; overlay = Overlay.TRANSACTION },
                                                        onToggleEnable = viewModel::toggleRecurringTransaction,
                                                        onUpdate = viewModel::updateRecurringTransaction,
                                                        onDelete = viewModel::deleteRecurringTransaction,
                                                        bottomContentPadding = activeBottomContentPadding,
                                                        applyStatusBarPadding = false,
                                                        onSettings = { openSettingsFromRoute(TopLevelDestination.Recurring.route) },
                                                    )
                                                    TopLevelDestination.Health.route -> DataHealthAuditScreen(
                                                        viewModel = viewModel,
                                                        onCreateBackup = onCreateBackup,
                                                        onBack = { selectTopLevelTab(TopLevelDestination.Home.route) },
                                                        bottomContentPadding = activeBottomContentPadding,
                                                        applyStatusBarPadding = false,
                                                        onSettings = { openSettingsFromRoute(TopLevelDestination.Health.route) },
                                                    )
                                                    TopLevelDestination.Drafts.route -> TransactionDraftsScreen(
                                                        drafts = pendingDrafts,
                                                        accounts = accounts,
                                                        categories = categories,
                                                        defaultAccountId = defaultAccountId,
                                                        people = people,
                                                        owed = owed,
                                                        onBack = { selectTopLevelTab(TopLevelDestination.Home.route) },
                                                        onOpenSettings = {
                                                            autoDraftReturnOverlay = Overlay.NONE
                                                            overlay = Overlay.NOTIFICATION_AUTO_DRAFT
                                                        },
                                                        onApprove = { draftId, linkPersonId ->
                                                            val target = pendingDrafts.find { it.id == draftId }
                                                            if (target != null && draftRequiresEditorBeforeApproval(target, accounts)) {
                                                                editingDraftId = target.id
                                                                editingDraftLinkPersonId = if (target.type == TransactionType.TRANSFER) null else linkPersonId
                                                                editingDraftHasExplicitLinkChoice = true
                                                                draftEditReturnOverlay = Overlay.NONE
                                                                overlay = Overlay.EDIT_DRAFT
                                                            } else {
                                                                viewModel.approveDraft(draftId, defaultAccountId, linkPersonId)
                                                            }
                                                        },
                                                        onEdit = { draft, linkPersonId ->
                                                            editingDraftId = draft.id
                                                            editingDraftLinkPersonId = linkPersonId
                                                            editingDraftHasExplicitLinkChoice = true
                                                            draftEditReturnOverlay = Overlay.NONE
                                                            overlay = Overlay.EDIT_DRAFT
                                                        },
                                                        onDismiss = viewModel::dismissDraft,
                                                        onIgnoreSimilar = viewModel::ignoreSimilarAlerts,
                                                        bottomContentPadding = activeBottomContentPadding,
                                                        applySystemBarPadding = false,
                                                        showBackButton = false,
                                                    )
                                                    TopLevelDestination.Import.route -> {
                                                        val importViewModel = rememberSpendWiseImportViewModel(context)
                                                        com.spendtrack.app.importer.ui.ImportScreen(
                                                            viewModel = importViewModel,
                                                            accounts = accounts,
                                                            categories = categories,
                                                            existingTransactions = transactions,
                                                            selectedUris = selectedStatementUris,
                                                            onSelectedUrisConsumed = onStatementUrisConsumed,
                                                            onPickFiles = onPickStatementFiles,
                                                            onBack = { selectTopLevelTab(TopLevelDestination.Home.route) },
                                                            bottomContentPadding = activeBottomContentPadding,
                                                            applyTopBarInsets = false,
                                                            showBackButton = false,
                                                            onSettings = { openSettingsFromRoute(TopLevelDestination.Import.route) },
                                                            onActiveFlowChange = { importFlowActive = it },
                                                        )
                                                    }
                                                    else -> {
                                                        val activeFdCount = remember(fixedDeposits) { fixedDeposits.count { it.status == FixedDepositStatus.ACTIVE } }
                                                        val activeRecurringCount = remember(recurringTransactions) { recurringTransactions.count { it.isEnabled } }
                                                        Settings(
                                                            accounts.size,
                                                            categories.size,
                                                            activeFdCount,
                                                            activeRecurringCount,
                                                            activeBottomContentPadding,
                                                            onBack = {
                                                                val target = resolveSafeBackTarget(previousRoute, activeNavDestinations)
                                                                overlay = Overlay.NONE
                                                                jumpToRoute(target)
                                                            },
                                                            onAccounts = { overlay = Overlay.ACCOUNTS },
                                                            onCategories = { overlay = Overlay.CATEGORIES },
                                                            onFixedDeposits = { overlay = Overlay.FIXED_DEPOSITS },
                                                            onRecurring = { overlay = Overlay.RECURRING_TRANSACTIONS },
                                                            onBudgets = { overlay = Overlay.BUDGETS },
                                                            onData = {
                                                                dataReturnOverlay = Overlay.NONE
                                                                overlay = Overlay.DATA
                                                            },
                                                            onDataHealthAudit = { overlay = Overlay.DATA_HEALTH_AUDIT },
                                                            onImportStatement = {
                                                                importReturnOverlay = Overlay.NONE
                                                                overlay = Overlay.IMPORT_STATEMENT
                                                            },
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
                                                            },
                                                            onProfile = {
                                                                profileReturnOverlay = Overlay.NONE
                                                                overlay = Overlay.PROFILE
                                                            },
                                                            onOpenLogin = {
                                                                loginReturnOverlay = Overlay.NONE
                                                                overlay = Overlay.AUTH_LOGIN
                                                            },
                                                            onOpenSignUp = {
                                                                signUpReturnOverlay = Overlay.NONE
                                                                overlay = Overlay.AUTH_SIGN_UP
                                                            },
                                                            showBackButton = false,
                                                            navBarStyle = navBarStyle,
                                                            navBarRoutes = navBarRoutes,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        TopLevelDestination.Spending.route -> spendingContent(nonTabBottomPadding)
                                        "accounts" -> AccountsScreen(
                                            accounts = accounts,
                                            bottomContentPadding = nonTabBottomPadding,
                                            defaultAccountId = defaultAccountId,
                                            onBack = { jumpToRoute("home") },
                                            onAdd = { name, card, opening, lastFour, limit, cycle, due, minBal, isSliceAtom, parentAccountId ->
                                                viewModel.addAccount(
                                                    name = name,
                                                    card = card,
                                                    opening = opening,
                                                    maskedNumber = lastFour,
                                                    creditLimit = limit,
                                                    statementCycle = cycle,
                                                    dueDay = due,
                                                    minimumBalance = minBal,
                                                    isSliceAtom = isSliceAtom,
                                                    parentAccountId = parentAccountId,
                                                )
                                            },
                                            onEditAccount = { account ->
                                                editingAccountId = account.id
                                                accountEditReturnOverlay = Overlay.NONE
                                                overlay = Overlay.EDIT_ACCOUNT
                                            },
                                            onPayCard = { card ->
                                                selectedCardPaymentCardId = card.id
                                                selectedCardPaymentAmount = null
                                                cardPaymentReturnOverlay = Overlay.NONE
                                                overlay = Overlay.CARD_PAYMENT
                                            },
                                            onSettings = { openSettingsFromRoute("accounts") }
                                        )
                                        else -> {
                                            val activeFdCount = remember(fixedDeposits) { fixedDeposits.count { it.status == FixedDepositStatus.ACTIVE } }
                                            val activeRecurringCount = remember(recurringTransactions) { recurringTransactions.count { it.isEnabled } }
                                            Settings(
                                                accounts.size,
                                                categories.size,
                                                activeFdCount,
                                                activeRecurringCount,
                                                nonTabBottomPadding,
                                                onBack = {
                                                    val target = resolveSafeBackTarget(previousRoute, activeNavDestinations)
                                                    overlay = Overlay.NONE
                                                    jumpToRoute(target)
                                                },
                                                onAccounts = { overlay = Overlay.ACCOUNTS },
                                                onCategories = { overlay = Overlay.CATEGORIES },
                                                onFixedDeposits = { overlay = Overlay.FIXED_DEPOSITS },
                                                onRecurring = { overlay = Overlay.RECURRING_TRANSACTIONS },
                                                onBudgets = { overlay = Overlay.BUDGETS },
                                                onData = {
                                                    dataReturnOverlay = Overlay.NONE
                                                    overlay = Overlay.DATA
                                                },
                                                onDataHealthAudit = { overlay = Overlay.DATA_HEALTH_AUDIT },
                                                onImportStatement = {
                                                    importReturnOverlay = Overlay.NONE
                                                    overlay = Overlay.IMPORT_STATEMENT
                                                },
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
                                                },
                                                onProfile = {
                                                    profileReturnOverlay = Overlay.NONE
                                                    overlay = Overlay.PROFILE
                                                },
                                                onOpenLogin = {
                                                    loginReturnOverlay = Overlay.NONE
                                                    overlay = Overlay.AUTH_LOGIN
                                                },
                                                onOpenSignUp = {
                                                    signUpReturnOverlay = Overlay.NONE
                                                    overlay = Overlay.AUTH_SIGN_UP
                                                },
                                                showBackButton = true,
                                                navBarStyle = navBarStyle,
                                                navBarRoutes = navBarRoutes,
                                            )
                                        }
                                    }
                                }
                                if (overlay == Overlay.LOAN_OWED_CHOOSER) {
                                    LoanOwedActionDialog(
                                        onLoan = { overlay = Overlay.ADD_LOAN },
                                        onOwed = { overlay = Overlay.ADD_OWED },
                                        onDismiss = { overlay = Overlay.NONE }
                                    )
                                }
                                AnimatedVisibility(
                                    visible = showBottomNav && navBarStyle == AppNavBarStyle.FLOATING_PILL,
                                    enter = SpendTrackMotion.chromeEnter(reducedMotion),
                                    exit = SpendTrackMotion.chromeExit(reducedMotion),
                                    modifier = Modifier.align(Alignment.BottomCenter),
                                ) {
                                    FloatingControls(
                                        destinations = activeNavDestinations,
                                        route = activePagerRoute,
                                        pagerState = topLevelPagerState,
                                        pendingDraftCount = pendingDraftCount,
                                        showAddFab = showFloatingFab,
                                        modifier = Modifier.onSizeChanged { floatingControlsHeightPx = it.height },
                                        changeRoute = selectTopLevelTab,
                                        add = openAddAction,
                                    )
                                }
                            }
                        }
                    }
                }
            }
                if (effectiveOverlay != Overlay.NONE || navBarStyle == AppNavBarStyle.FLOATING_PILL) {
                    val snackbarBottomPadding = when {
                        effectiveOverlay == Overlay.NONE && isTopLevelTabRoute(route, activeNavDestinations) ->
                            floatingBottomContentPadding
                        effectiveOverlay == Overlay.EDIT_ACCOUNT ||
                            effectiveOverlay == Overlay.EDIT_LOAN ||
                            effectiveOverlay == Overlay.ADD_LOAN ||
                            effectiveOverlay == Overlay.ADD_OWED ->
                            navBarsBottom + 84.dp
                        else -> navBarsBottom + 16.dp
                    }
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = snackbarBottomPadding)
                    )
                }
            }
            if (isAppLocked) {
                Dialog(
                    onDismissRequest = {},
                    properties = DialogProperties(
                        dismissOnBackPress = false,
                        dismissOnClickOutside = false,
                        securePolicy = SecureFlagPolicy.SecureOn,
                        usePlatformDefaultWidth = false,
                        decorFitsSystemWindows = false,
                    ),
                ) {
                    BiometricLockScreen(onUnlockRequest)
                }
            }
        }
    }
}

internal fun resolveSafeBackTarget(
    previousRoute: String,
    activeDestinations: List<TopLevelDestination>,
): String {
    if (previousRoute.isBlank() || previousRoute == TopLevelDestination.Settings.route) {
        return TopLevelDestination.Home.route
    }
    return if (previousRoute == TopLevelDestination.Accounts.route ||
        previousRoute == TopLevelDestination.Spending.route || isTopLevelTabRoute(previousRoute, activeDestinations)) {
        previousRoute
    } else {
        TopLevelDestination.Home.route
    }
}

@Composable
private fun rememberSpendWiseImportViewModel(context: android.content.Context): com.spendtrack.app.importer.ui.ImportViewModel {
    val importRepo = remember(context) {
        com.spendtrack.app.importer.repository.ImportRepository(DatabaseProvider.get(context.applicationContext))
    }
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
    return viewModel(
        factory = object : androidx.lifecycle.ViewModelProvider.Factory {
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                @Suppress("UNCHECKED_CAST")
                return com.spendtrack.app.importer.ui.ImportViewModel(importRepo, parsers) as T
            }
        }
    )
}

@Composable
private fun NavBarDestinationIcon(
    destination: TopLevelDestination,
    selected: Boolean,
    pendingDraftCount: Int,
    useSelectedVariant: Boolean,
    modifier: Modifier = Modifier,
) {
    val iconVector = if (useSelectedVariant && selected) destination.selectedIcon else destination.icon
    val showBadge = destination == TopLevelDestination.Drafts && pendingDraftCount > 0
    if (showBadge) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ) {
                    val badgeLabel = if (pendingDraftCount > 9) "9+" else pendingDraftCount.toString()
                    Text(badgeLabel, maxLines = 1, softWrap = false)
                }
            }
        ) {
            Icon(
                imageVector = iconVector,
                contentDescription = destination.label,
                modifier = modifier,
            )
        }
    } else {
        Icon(
            imageVector = iconVector,
            contentDescription = destination.label,
            modifier = modifier,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun FloatingControls(
    destinations: List<TopLevelDestination>,
    route: String,
    pagerState: PagerState,
    pendingDraftCount: Int,
    showAddFab: Boolean = true,
    modifier: Modifier = Modifier,
    changeRoute: (String) -> Unit,
    add: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()
    val tabCount = destinations.size.coerceIn(MIN_NAV_BAR_TABS, MAX_NAV_BAR_TABS)
    val selectedTabIndex by remember(pagerState, destinations) {
        derivedStateOf {
            val maxTabPosition = (destinations.size - 1).coerceAtLeast(0).toFloat()
            (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, maxTabPosition)
                .roundToInt()
                .coerceIn(0, destinations.lastIndex)
        }
    }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 18.dp)
    ) {
        val availableWidth = (maxWidth - 24.dp).coerceAtLeast(240.dp)
        val preferredFabSize = if (tabCount >= 5) 64.dp else 68.dp
        val fabCornerRadius = if (tabCount >= 5) 20.dp else 22.dp
        val preferredGap = 12.dp
        val pillHorizontalPadEach = if (tabCount <= 4) 8.dp else 6.dp
        val slotGapDp = when {
            tabCount <= 3 -> 6.dp
            tabCount == 4 -> 4.dp
            else -> 2.dp
        }
        val maxSlotWidthForScreen = (availableWidth - preferredFabSize - preferredGap - pillHorizontalPadEach * 2 - slotGapDp * (tabCount - 1)) / tabCount
        val slotWidthDp = minOf(
            when {
                tabCount <= 3 -> 54.dp
                tabCount == 4 -> 48.dp
                else -> 44.dp
            },
            maxSlotWidthForScreen
        ).coerceAtLeast(36.dp)
        val slotHeightDp = if (tabCount >= 5) 44.dp else 46.dp
        val fabSizeDp = minOf(
            preferredFabSize,
            (availableWidth - preferredGap - pillHorizontalPadEach * 2 - slotWidthDp * tabCount - slotGapDp * (tabCount - 1)).coerceAtLeast(52.dp)
        )
        val iconSizeDp = if (tabCount >= 5) 21.dp else 23.dp

        Layout(
            content = {
                // Measurable 0: Expressive Floating Navigation Pill
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp,
                ) {
                    val slotPitchPx = with(LocalDensity.current) { (slotWidthDp + slotGapDp).toPx() }
                    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                    val maxTabPosition = (destinations.size - 1).coerceAtLeast(0).toFloat()
                    Box(modifier = Modifier.padding(horizontal = pillHorizontalPadEach, vertical = 6.dp)) {
                        // Composite-only sliding capsule indicator synced directly with pager scroll progress
                        Box(
                            modifier = Modifier
                                .size(width = slotWidthDp, height = slotHeightDp)
                                .graphicsLayer {
                                    val pagerPosition = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                                        .coerceIn(0f, maxTabPosition)
                                    translationX = (if (isRtl) -pagerPosition else pagerPosition) * slotPitchPx
                                }
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(slotGapDp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            destinations.forEachIndexed { index, destination ->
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
                                    NavBarDestinationIcon(
                                        destination = destination,
                                        selected = isSelected,
                                        pendingDraftCount = pendingDraftCount,
                                        useSelectedVariant = false,
                                        modifier = Modifier.size(iconSizeDp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Measurable 1: Independent Expressive FAB positioned immediately to the right of the centered pill
                Box {
                    AnimatedVisibility(
                        visible = showAddFab,
                        enter = if (reducedMotion) {
                            SpendTrackMotion.fabEnter(reducedMotion = true)
                        } else {
                            SpendTrackMotion.fabEnter(reducedMotion = false) +
                                expandHorizontally(
                                    animationSpec = tween(160, easing = SpendTrackMotion.EaseOut),
                                    expandFrom = Alignment.Start,
                                )
                        },
                        exit = if (reducedMotion) {
                            SpendTrackMotion.fabExit(reducedMotion = true)
                        } else {
                            SpendTrackMotion.fabExit(reducedMotion = false) +
                                shrinkHorizontally(
                                    animationSpec = tween(120, easing = SpendTrackMotion.EaseOut),
                                    shrinkTowards = Alignment.Start,
                                )
                        },
                    ) {
                        val fabInteractionSource = remember { MutableInteractionSource() }
                        FloatingActionButton(
                            onClick = {
                                haptics.click()
                                add()
                            },
                            interactionSource = fabInteractionSource,
                            modifier = Modifier
                                .size(fabSizeDp)
                                .pressScale(fabInteractionSource, targetScale = SpendTrackMotion.ScaleIcon),
                            shape = RoundedCornerShape(fabCornerRadius),
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            elevation = FloatingActionButtonDefaults.elevation(
                                defaultElevation = 8.dp,
                                pressedElevation = 12.dp,
                            ),
                        ) {
                            val fabDesc = if (route == TopLevelDestination.LoansOwed.route) {
                                "Add Loan or Owed Entry"
                            } else {
                                "Add Transaction"
                            }
                            Icon(
                                Icons.Default.Add,
                                contentDescription = fabDesc,
                                modifier = Modifier.size(if (tabCount >= 5) 26.dp else 28.dp),
                            )
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { measurables, constraints ->
            val pillPlaceable = measurables[0].measure(constraints.copy(minWidth = 0, minHeight = 0))
            val fabPlaceable = measurables[1].measure(constraints.copy(minWidth = 0, minHeight = 0))

            val layoutWidth = constraints.maxWidth
            val layoutHeight = maxOf(pillPlaceable.height, fabPlaceable.height)

            val hasVisibleFab = fabPlaceable.width > 0 && fabPlaceable.height > 0
            val preferredGapPx = preferredGap.roundToPx()
            val minGapPx = 6.dp.roundToPx()
            val minMarginPx = 12.dp.roundToPx()
            var gapPx = if (hasVisibleFab) preferredGapPx else 0
            var totalWidth = pillPlaceable.width + gapPx + fabPlaceable.width
            if (hasVisibleFab && totalWidth > layoutWidth - 2 * minMarginPx) {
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
                if (hasVisibleFab) {
                    fabPlaceable.placeRelative(fabX, fabY)
                }
            }
        }
    }
}

@Composable
private fun MaterialNavigationBar(
    destinations: List<TopLevelDestination>,
    route: String,
    pagerState: PagerState,
    pendingDraftCount: Int,
    isTrueBlack: Boolean,
    onSelect: (String) -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val selectedTabIndex by remember(pagerState, destinations) {
        derivedStateOf {
            val maxTabPosition = (destinations.size - 1).coerceAtLeast(0).toFloat()
            (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, maxTabPosition)
                .roundToInt()
                .coerceIn(0, destinations.lastIndex)
        }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        if (isTrueBlack) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
            )
        }
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            windowInsets = NavigationBarDefaults.windowInsets,
        ) {
            destinations.forEachIndexed { index, destination ->
                val isSelected = selectedTabIndex == index
                NavigationBarItem(
                    selected = isSelected,
                    alwaysShowLabel = true,
                    onClick = {
                        if (pagerState.currentPage != index || pagerState.isScrollInProgress || route != destination.route) {
                            haptics.selection()
                            onSelect(destination.route)
                        }
                    },
                    icon = {
                        NavBarDestinationIcon(
                            destination = destination,
                            selected = isSelected,
                            pendingDraftCount = pendingDraftCount,
                            useSelectedVariant = true,
                        )
                    },
                    label = {
                        Text(
                            text = destination.label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}

internal fun resolveLinkedSettlementPersonByTxId(
    owed: List<OwedEntity>,
    settlementAllocations: List<SettlementAllocationEntity>,
    transactions: List<TransactionEntity> = emptyList(),
    people: List<PersonEntity> = emptyList(),
): Map<Long, String> = buildMap {
    val activeAllocations = settlementAllocations.filter { it.deletedAt == null }
    val activeOwed = owed.filter { it.deletedAt == null }
    val activePeople = people.filter { it.deletedAt == null }

    activeAllocations.forEach { alloc ->
        if (alloc.personName.isNotBlank()) {
            putIfAbsent(alloc.settlementTransactionId, alloc.personName)
        }
    }
    activeOwed.forEach { entry ->
        val txId = entry.linkedTransactionId ?: return@forEach
        if (entry.personName.isNotBlank()) {
            putIfAbsent(txId, entry.personName)
        }
    }
    if (transactions.isNotEmpty()) {
        val allocsByTxId = activeAllocations.groupBy { it.settlementTransactionId }
        val owedByLinkedTxId = activeOwed
            .filter { it.linkedTransactionId != null }
            .associateBy { it.linkedTransactionId!! }
        transactions.forEach { tx ->
            if (tx.id !in this) {
                val fallback = LegacySettlementFallbackResolver.resolve(
                    tx = tx,
                    allocationsForTx = allocsByTxId[tx.id].orEmpty(),
                    linkedOwedForTx = owedByLinkedTxId[tx.id],
                    owed = activeOwed,
                    people = activePeople,
                    normalizePersonName = PersonalLedgerCalculator::normalizePersonKey,
                )
                if (fallback != null && fallback.personName.isNotBlank()) {
                    putIfAbsent(tx.id, fallback.personName)
                }
            }
        }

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
    val reducedMotion = rememberReducedMotionEnabled()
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
        animationSpec = if (reducedMotion) snap() else tween(SpendTrackMotion.DurationNormal, easing = SpendTrackMotion.EaseOut),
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
                    top = if (onEdit != null || onDelete != null) 10.dp else 14.dp,
                    end = if (onEdit != null || onDelete != null) 4.dp else 16.dp,
                    bottom = if (onEdit != null || onDelete != null) 10.dp else 14.dp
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
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (onEdit != null) {
                        val editInteractionSource = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = { haptics.click(); onEdit(transaction) },
                            shapes = IconButtonDefaults.shapes(),
                            interactionSource = editInteractionSource,
                            modifier = Modifier
                                .size(48.dp)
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
                                .size(48.dp)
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

private val TrendTriangleUpVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "TrendTriangleUp",
        defaultWidth = 10.dp,
        defaultHeight = 10.dp,
        viewportWidth = 10f,
        viewportHeight = 10f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(5.0f, 1.36f)
            lineTo(9.2f, 8.64f)
            lineTo(0.8f, 8.64f)
            close()
        }
    }.build()
}

private val TrendTriangleDownVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "TrendTriangleDown",
        defaultWidth = 10.dp,
        defaultHeight = 10.dp,
        viewportWidth = 10f,
        viewportHeight = 10f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(0.8f, 1.36f)
            lineTo(9.2f, 1.36f)
            lineTo(5.0f, 8.64f)
            close()
        }
    }.build()
}

@Composable internal fun MetricTrendPill(
    trend: MetricTrend,
    @Suppress("UNUSED_PARAMETER") onTintedContainer: Boolean = false,
) {
    val trendColor = if (trend.isPositive) {
        SpendTrackThemeTokens.semanticColors.positive
    } else {
        MaterialTheme.colorScheme.error
    }
    // Use an opaque tinted container across all KPI cards (including indigo Net Worth)
    // so positive/negative pills never darken or shift tone on tinted surfaces.
    val pillBackground = trendColor.copy(alpha = 0.18f).compositeOver(MaterialTheme.colorScheme.surfaceContainerLow)
    Surface(
        shape = RoundedCornerShape(100),
        color = pillBackground
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = if (trend.isUp) TrendTriangleUpVector else TrendTriangleDownVector,
                contentDescription = if (trend.isUp) "Up" else "Down",
                tint = trendColor,
                modifier = Modifier.size(10.dp)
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
