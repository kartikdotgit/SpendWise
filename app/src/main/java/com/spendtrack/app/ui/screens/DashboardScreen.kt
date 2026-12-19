package com.spendtrack.app.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.ui.DailyTransactionBarChart
import com.spendtrack.app.ui.MetricTrend
import com.spendtrack.app.ui.MetricTrendPill
import com.spendtrack.app.ui.TransactionCard
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.components.ExpressiveSectionTitle
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.components.isolateHorizontalCarouselGestures
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.dashboard.DashboardSkeleton
import com.spendtrack.app.ui.dashboard.DashboardUiState
import com.spendtrack.app.ui.dashboard.PendingBill
import com.spendtrack.app.ui.dashboard.TopBudgetCategoriesEmptyCard
import com.spendtrack.app.ui.dashboard.TopBudgetCategoryCard
import com.spendtrack.app.ui.displayMonth
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.domain.money
import com.spendtrack.app.ui.notifications.PendingDraftsBanner
import com.spendtrack.app.ui.spending.MonthSelectorDialog
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

private val DashboardDayMonthYearFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val DashboardDayMonthFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CreditCardBillAlertSection(
    pendingBills: List<PendingBill>,
    onPayCard: (PendingBill) -> Unit,
    modifier: Modifier = Modifier,
    amountsHidden: Boolean = false,
) {
    val haptics = rememberSpendTrackHaptics()
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotionEnabled()
    val pagerState = rememberPagerState(pageCount = { pendingBills.size })

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .isolateHorizontalCarouselGestures()
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("DashboardCreditCardBillCarousel"),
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
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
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
                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Text(
                                    text = card.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val cycleSubtitle = remember(card.maskedNumber, bill.prevStatementDate, bill.currStatementDate) {
                                    val masked = card.maskedNumber.takeIf { it.isNotBlank() }?.let { "•••• $it" }
                                    val startLabel = "${bill.prevStatementDate.dayOfMonth} ${bill.prevStatementDate.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}"
                                    val endLabel = "${bill.currStatementDate.dayOfMonth} ${bill.currStatementDate.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}"
                                    listOfNotNull(masked, "$startLabel - $endLabel").joinToString(" · ")
                                }
                                Text(
                                    text = cycleSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (pendingBills.size > 1) {
                            Surface(
                                onClick = {
                                    haptics.selection()
                                    val nextPage = (page + 1) % pendingBills.size
                                    coroutineScope.launch {
                                        if (reducedMotion) pagerState.scrollToPage(nextPage) else pagerState.animateScrollToPage(nextPage)
                                    }
                                },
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
                                text = com.spendtrack.app.domain.formatMaskedMoney(bill.statementAmountPaise, amountsHidden),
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
                    val cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                    val pagePos = if (reducedMotion) {
                        pagerState.currentPage.toFloat()
                    } else {
                        (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                            .coerceIn(0f, (dotCount - 1).toFloat())
                    }
                    var cursorX = 0f
                    for (index in 0 until dotCount) {
                        val activeFactor = (1f - abs(pagePos - index)).coerceIn(0f, 1f)
                        val dotW = inactiveW + (activeW - inactiveW) * activeFactor
                        drawRoundRect(
                            color = lerp(inactiveDotColor, activeDotColor, activeFactor),
                            topLeft = Offset(cursorX, 0f),
                            size = Size(dotW, size.height),
                            cornerRadius = cornerRadius,
                        )
                        cursorX += dotW + gapPx
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberDashboardLazyListState(): LazyListState =
    rememberLazyListState(
        cacheWindow = LazyLayoutCacheWindow(ahead = 640.dp, behind = 720.dp)
    )

@Composable
internal fun Dashboard(
    uiState: DashboardUiState,
    bottomContentPadding: Dp,
    listState: LazyListState = rememberDashboardLazyListState(),
    onMonthSelected: (YearMonth) -> Unit,
    onOpenNetWorthBreakdown: () -> Unit,
    onPayCard: (PendingBill) -> Unit,
    onSettings: () -> Unit,
    onOpenDrafts: () -> Unit = {},
    onModalVisibilityChange: (Boolean) -> Unit = {},
    onRetryRead: (() -> Unit)? = null,
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val context = LocalContext.current
    val amountsHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val targetMode = when (uiState) {
        DashboardUiState.Loading -> 0
        is DashboardUiState.Error -> 1
        is DashboardUiState.Ready -> 2
    }
    Crossfade(
        targetState = targetMode,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            tween(
                durationMillis = SpendTrackMotion.DurationDialog,
                easing = SpendTrackMotion.EaseOut,
            )
        },
        label = "DashboardHydrationCrossfade",
        modifier = Modifier.fillMaxSize()
    ) { mode ->
        when (mode) {
            0 -> {
                DashboardSkeleton(
                    bottomContentPadding = bottomContentPadding,
                    amountsHidden = amountsHidden,
                    onToggleAmountsHidden = { UserProfilePreferences.setAmountsHidden(context, !amountsHidden) },
                    onSettings = onSettings,
                    reducedMotion = reducedMotion
                )
            }
            1 -> {
                val errState = uiState as? DashboardUiState.Error ?: return@Crossfade
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 24.dp)
                        .testTag("DashboardReadErrorState"),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ExpressiveEmptyStateCard(
                        title = "Unable to Load Dashboard",
                        message = errState.message,
                        icon = Icons.Outlined.AccountBalanceWallet,
                        accentColor = MaterialTheme.colorScheme.error,
                    )
                    if (onRetryRead != null) {
                        FilledTonalButton(
                            onClick = onRetryRead,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("DashboardReadRetryButton"),
                        ) {
                            Text("Retry")
                        }
                    }
                }
            }
            else -> {
                val readyState = uiState as? DashboardUiState.Ready ?: return@Crossfade
                DashboardContent(
                    state = readyState,
                    bottomContentPadding = bottomContentPadding,
                    listState = listState,
                    amountsHidden = amountsHidden,
                    onToggleAmountsHidden = { UserProfilePreferences.setAmountsHidden(context, !amountsHidden) },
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
}

@Composable
private fun DashboardContent(
    state: DashboardUiState.Ready,
    bottomContentPadding: Dp,
    listState: LazyListState = rememberDashboardLazyListState(),
    amountsHidden: Boolean = false,
    onToggleAmountsHidden: () -> Unit = {},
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
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .testTag("DashboardLazyColumn"),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "dashboard_header", contentType = "dashboard_header") {
            Row(
                Modifier
                    .fillMaxWidth()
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
                            val dayOfWeek = today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                            val dateText = if (isCurrentMonthBadge) {
                                "$dayOfWeek, ${today.format(DashboardDayMonthYearFormatter)}"
                            } else {
                                val shortDay = today.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
                                "${displayMonth(selectedMonth)} ($shortDay, ${today.format(DashboardDayMonthFormatter)})"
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val visibilityInteraction = remember { MutableInteractionSource() }
                    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                    FilledTonalIconButton(
                        onClick = { haptics.selection(); onToggleAmountsHidden() },
                        shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        interactionSource = visibilityInteraction,
                        modifier = Modifier
                            .size(44.dp)
                            .pressScale(visibilityInteraction)
                    ) {
                        Icon(
                            if (amountsHidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (amountsHidden) "Show amounts" else "Hide amounts"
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
        }
        item(key = "dashboard_net_worth", contentType = "dashboard_summary_card") {
            val netWorthHiddenOrValid = when {
                amountsHidden -> "₹••••"
                state.netWorthBreakdown.needsReview -> "Unavailable"
                else -> money(state.netWorthBreakdown.netWorthPaise)
            }
            SummaryCard(
                title = "Net Worth",
                value = netWorthHiddenOrValid,
                sub = "",
                trend = if (amountsHidden || state.netWorthBreakdown.needsReview || state.netWorthBreakdown.previousNetWorthNeedsReview) {
                    null
                } else {
                    state.netWorthBreakdown.trend
                },
                onClick = onOpenNetWorthBreakdown
            )
        }
        if (state.pendingDraftCount > 0) {
            item(key = "dashboard_drafts_banner", contentType = "dashboard_drafts_banner") {
                PendingDraftsBanner(
                    pendingCount = state.pendingDraftCount,
                    onClick = onOpenDrafts
                )
            }
        }
        item(key = "dashboard_metrics_row_1", contentType = "dashboard_metrics_row") {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallMetric(
                    if (isCurrentMonth) "This Month" else "Spending",
                    when {
                        amountsHidden -> "₹••••"
                        state.spendingNeedsReview -> "Unavailable"
                        else -> money(state.monthSpendingPaise)
                    },
                    Modifier.weight(1f).fillMaxHeight(),
                    if (amountsHidden || state.spendingNeedsReview || state.spendingTrendUnavailable) null else state.spendingTrend,
                )
                SmallMetric(
                    "Income",
                    when {
                        amountsHidden -> "₹••••"
                        state.incomeNeedsReview -> "Unavailable"
                        else -> money(state.monthIncomePaise)
                    },
                    Modifier.weight(1f).fillMaxHeight(),
                    if (amountsHidden || state.incomeNeedsReview || state.incomeTrendUnavailable) null else state.incomeTrend,
                )
            }
        }
        item(key = "dashboard_metrics_row_2", contentType = "dashboard_metrics_row") {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallMetric(
                    "Savings",
                    when {
                        amountsHidden -> "₹••••"
                        state.savingsNeedsReview -> "Unavailable"
                        else -> money(state.availableSavingsPaise)
                    },
                    Modifier.weight(1f).fillMaxHeight(),
                    if (amountsHidden || state.savingsNeedsReview || state.savingsTrendUnavailable) null else state.savingsTrend,
                )
                SmallMetric(
                    "Card Dues",
                    when {
                        amountsHidden -> "₹••••"
                        state.cardDuesNeedsReview -> "Unavailable"
                        else -> money(state.cardDuesPaise)
                    },
                    Modifier.weight(1f).fillMaxHeight(),
                    if (amountsHidden || state.cardDuesNeedsReview || state.cardDuesTrendUnavailable) null else state.cardDuesTrend,
                )
            }
        }
        if (state.pendingBills.isNotEmpty()) {
            item(key = "dashboard_cc_bills", contentType = "dashboard_cc_bills") {
                CreditCardBillAlertSection(
                    pendingBills = state.pendingBills,
                    onPayCard = onPayCard,
                    amountsHidden = amountsHidden,
                )
            }
        }
        item(key = "dashboard_daily_chart", contentType = "dashboard_daily_chart") {
            DailyTransactionBarChart(
                transactions = state.allTransactions,
                selectedMonth = selectedMonth,
                precomputedSeries = state.dailySpendingSeries,
                reducedMotion = reducedMotion,
                amountsHidden = amountsHidden,
            )
        }
        item(key = "dashboard_budgets_title", contentType = "dashboard_section_title") {
            ExpressiveSectionTitle(
                title = "Top Budgets",
                badgeText = if (state.topBudgets.isNotEmpty()) "${state.topBudgets.size}" else null
            )
        }
        if (state.topBudgets.isEmpty()) {
            item(key = "dashboard_budgets_empty", contentType = "dashboard_empty_card") { TopBudgetCategoriesEmptyCard() }
        } else {
            items(state.topBudgets, key = { "top_budget_${it.categoryId}" }, contentType = { "dashboard_top_budget" }) { item ->
                TopBudgetCategoryCard(item, amountsHidden = amountsHidden)
            }
        }
        item(key = "dashboard_recent_title", contentType = "dashboard_section_title") {
            ExpressiveSectionTitle(
                title = "Recent Activity",
                badgeText = if (state.totalTransactionCount > 0) "${minOf(state.totalTransactionCount, 5)}" else null
            )
        }
        if (state.recentTransactions.isEmpty()) {
            item(key = "dashboard_recent_empty", contentType = "dashboard_empty_card") {
                ExpressiveEmptyStateCard(
                    title = "No Transactions Yet",
                    message = "Tap + to record your first transaction",
                    icon = Icons.Outlined.AccountBalanceWallet
                )
            }
        } else {
            items(state.recentTransactions, key = { "recent_tx_${it.id}" }, contentType = { "dashboard_recent_tx" }) { t ->
                TransactionCard(
                    transaction = t,
                    accounts = state.accounts,
                    categories = state.categories,
                    accountMap = state.accountMap,
                    categoryMap = state.categoryMap,
                    amountsHidden = amountsHidden,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun SummaryCard(
    title: String,
    value: String,
    sub: String,
    trend: MetricTrend? = null,
    onClick: (() -> Unit)? = null,
) {
    val isNetWorth = title == "Net Worth"
    val haptics = rememberSpendTrackHaptics()
    val cardInteraction = remember { MutableInteractionSource() }
    val valueStyle = (if (isNetWorth) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge)
        .copy(fontWeight = FontWeight.Bold)
        .tabular()

    val cardShape = if (isNetWorth) MaterialTheme.shapes.extraExtraLarge else MaterialTheme.shapes.extraLarge
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier
                        .pressScale(cardInteraction, targetScale = 0.985f)
                        .clip(cardShape)
                        .clickable(interactionSource = cardInteraction, indication = LocalIndication.current) {
                            haptics.click()
                            onClick()
                        }
                } else {
                    Modifier
                }
            ),
        shape = cardShape,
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
                modifier = Modifier.weight(1f),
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
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        value,
                        style = valueStyle,
                        color = if (isNetWorth) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        autoSize = if (value == "₹••••") {
                            null
                        } else {
                            TextAutoSize.StepBased(
                                minFontSize = 16.sp,
                                maxFontSize = valueStyle.fontSize,
                                stepSize = 1.sp
                            )
                        }
                    )
                    if (trend != null) {
                        MetricTrendPill(trend, onTintedContainer = isNetWorth)
                    }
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

@Composable
internal fun SmallMetric(
    title: String,
    value: String,
    modifier: Modifier,
    trend: MetricTrend? = null
) {
    val valueStyle = MaterialTheme.typography.titleMedium.copy(
        fontSize = 15.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp
    ).tabular()

    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(end = if (trend != null) 6.dp else 0.dp)
                )
                if (trend != null) {
                    MetricTrendPill(trend)
                }
            }
            Text(
                value,
                style = valueStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
                autoSize = if (value == "₹••••") {
                    null
                } else {
                    TextAutoSize.StepBased(
                        minFontSize = 11.sp,
                        maxFontSize = valueStyle.fontSize,
                        stepSize = 1.sp
                    )
                }
            )
        }
    }
}
