package com.spendtrack.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.RecurringTransactionEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.SharedExpenseHelper
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.SettlementCommand
import com.spendtrack.app.data.repository.SettlementTarget
import com.spendtrack.app.data.repository.SettlementLedgerManager
import com.spendtrack.app.data.repository.SettlementRoundOffPolicy
import com.spendtrack.app.ui.ActionIcon
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveConnectedButtonGroup
import com.spendtrack.app.ui.components.ExpressiveDateButton
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveSectionTitle
import com.spendtrack.app.ui.components.ExpressiveSelectionField
import com.spendtrack.app.ui.components.ExpressiveSettingsSectionHeader
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.components.ExpressiveWavyProgressBar
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.domain.PersonLedgerSummary
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.domain.SettlementTransactionMatcher
import com.spendtrack.app.ui.formatDdMmmYyyy
import com.spendtrack.app.ui.formatEpochDate
import com.spendtrack.app.domain.formatIndianTrimmedMoney
import com.spendtrack.app.domain.formatPaiseInput
import com.spendtrack.app.domain.money
import com.spendtrack.app.domain.parsePaise
import com.spendtrack.app.domain.parsePercentBps
import com.spendtrack.app.ui.formatDate
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.ledger.LoanRepaymentHistoryCalculator
import com.spendtrack.app.ui.ledger.LoanRepaymentRecord
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun LoansOwed(
    loans: List<LoanEntity>,
    owed: List<OwedEntity>,
    settlementAllocations: List<SettlementAllocationEntity> = emptyList(),
    accounts: List<AccountEntity> = emptyList(),
    transactions: List<TransactionEntity> = emptyList(),
    bottomContentPadding: Dp,
    listState: LazyListState = rememberLazyListState(),
    onEditLoan: (LoanEntity) -> Unit,
    onRepayLoan: (Long, Long, Long) -> Unit,
    onOpenPersonLedger: (String) -> Unit,
    onSquareOffPerson: (String) -> Unit,
    onSettings: () -> Unit,
    onModalVisibilityChange: (Boolean) -> Unit = {}
) {
    val haptics = rememberSpendTrackHaptics()
    val coroutineScope = rememberCoroutineScope()
    val personSummaries = remember(owed, settlementAllocations, transactions) {
        PersonalLedgerCalculator.forDisplay(owed, settlementAllocations, transactions)
    }
    val visiblePersonSummaries = remember(personSummaries) { PersonalLedgerCalculator.filterActive(personSummaries) }
    val totals = remember(personSummaries) {
        if (personSummaries.any { it.needsReview }) null else try {
            PersonalLedgerCalculator.calculateTotals(personSummaries)
        } catch (_: ArithmeticException) {
            null
        }
    }
    var repayingLoan by remember { mutableStateOf<LoanEntity?>(null) }
    var historyLoan by remember { mutableStateOf<LoanEntity?>(null) }
    var squaringOffSummary by remember { mutableStateOf<PersonLedgerSummary?>(null) }
    val hasModalOpen = repayingLoan != null || historyLoan != null || squaringOffSummary != null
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
        item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallMetric("Owed to you", totals?.first?.let { money(it) } ?: "Unavailable", Modifier.weight(1f).fillMaxHeight())
                SmallMetric("You owe", totals?.second?.let { money(it) } ?: "Unavailable", Modifier.weight(1f).fillMaxHeight())
            }
        }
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
                onEditDetails = {
                    haptics.click()
                    onEditLoan(loan)
                },
                onQuickRepay = {
                    haptics.click()
                    repayingLoan = loan
                },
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
                summary.needsReview -> "Review balance"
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
            LoanRepaymentHistoryCalculator.repaymentsForLoan(selectedLoan, transactions)
        }
        LoanHistoryDialog(
            loan = selectedLoan,
            repayments = repayments,
            accounts = accounts,
            onDismiss = { historyLoan = null },
            onEditLoan = {
                historyLoan = null
                onEditLoan(selectedLoan)
            }
        )
    }
    repayingLoan?.let { loan ->
        LoanRepaySheet(
            loan = loan,
            accounts = accounts,
            onDismiss = { repayingLoan = null },
            onRepay = { accountId, amount ->
                haptics.confirm()
                onRepayLoan(loan.id, accountId, amount)
                repayingLoan = null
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
                    if (summary.needsReview) "Unavailable" else money(summary.netAmountPaise),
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
internal fun PersonLedgerDetailScreen(
    summary: PersonLedgerSummary,
    personId: Long?,
    owedEntries: List<OwedEntity>,
    settlementAllocations: List<SettlementAllocationEntity> = emptyList(),
    transactions: List<TransactionEntity>,
    accounts: List<AccountEntity>,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onUpdateOwed: (OwedEntity) -> Unit,
    onDeleteOwed: (OwedEntity) -> Unit,
    onConfirmSettlement: (SettlementCommand) -> Unit,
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
    val personOwedIds = remember(summary.entries) {
        summary.entries.map { it.id }.toSet()
    }
    val personLinkedTxIds = remember(summary.entries, settlementAllocations, personOwedIds) {
        val ids = summary.entries.mapNotNullTo(HashSet()) { it.linkedTransactionId }
        settlementAllocations.forEach { alloc ->
            if (alloc.owedId in personOwedIds) ids += alloc.settlementTransactionId
        }
        ids
    }
    val allocationsByOwedId = remember(settlementAllocations) {
        settlementAllocations.groupBy { it.owedId }
    }
    val groupRoundOffsByGroupId = remember(transactions) {
        buildMap<String, TransactionEntity> {
            transactions.forEach { tx ->
                val groupId = tx.settlementGroupId
                if (tx.isSettlementRoundoff && !groupId.isNullOrBlank()) {
                    put(groupId, tx)
                }
            }
        }
    }
    val personGroupRoundOffs = remember(personOwedIds, personLinkedTxIds, settlementAllocations, transactions) {
        SettlementRoundOffPolicy.resolvePersonGroupRoundOffTransactions(
            personOwedIds = personOwedIds,
            personLinkedTxIds = personLinkedTxIds,
            allocations = settlementAllocations,
            transactions = transactions,
        )
    }
    val inlineRenderedGroupRoundOffIds = remember(summary.entries, allocationsByOwedId, txMap, groupRoundOffsByGroupId) {
        val ids = HashSet<Long>()
        summary.entries.forEach { entry ->
            val isLinkedSettlement = !PersonalLedgerCalculator.isPrincipal(entry, txMap[entry.linkedTransactionId])
            if (isLinkedSettlement) {
                val linkedTx = entry.linkedTransactionId?.let { txMap[it] }
                linkedTx?.settlementGroupId?.let { groupId ->
                    groupRoundOffsByGroupId[groupId]?.let { ids += it.id }
                }
            } else {
                allocationsByOwedId[entry.id].orEmpty().forEach { alloc ->
                    ids += alloc.settlementTransactionId
                    val allocTx = txMap[alloc.settlementTransactionId]
                    allocTx?.settlementGroupId?.let { groupId ->
                        groupRoundOffsByGroupId[groupId]?.let { ids += it.id }
                    }
                }
            }
        }
        ids
    }
    val unattachedGroupRoundOffs = remember(personGroupRoundOffs, inlineRenderedGroupRoundOffIds) {
        personGroupRoundOffs.filter { it.id !in inlineRenderedGroupRoundOffIds }
    }
    var managingOwed by remember { mutableStateOf<OwedEntity?>(null) }
    var settlingOwed by remember { mutableStateOf<OwedEntity?>(null) }
    var settlingNet by remember { mutableStateOf(false) }
    var confirmingSquareOff by remember { mutableStateOf(false) }
    var confirmingQuickClose by remember { mutableStateOf(false) }

    val netTitle = when {
        summary.needsReview -> "Review balance"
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
                        if (summary.needsReview) "Unavailable" else money(summary.netAmountPaise),
                        style = MaterialTheme.typography.headlineMedium.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = heroContent
                    )
                    Text(
                        if (summary.needsReview) {
                            "This balance exceeds the supported range. Review the original entries."
                        } else if (summary.canSquareOff) {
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
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { haptics.click(); settlingNet = true },
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Settle Up (${money(summary.netAmountPaise)})")
                            }
                            if (summary.netAmountPaise in 1L..SettlementLedgerManager.QUICK_CLOSE_MAX_PAISE) {
                                FilledTonalButton(
                                    onClick = { haptics.click(); confirmingQuickClose = true },
                                    shapes = ButtonDefaults.shapes(),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Round off & Close")
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            ExpressiveSectionTitle(
                title = "Settlement Records",
                badgeText = "${summary.entries.size + unattachedGroupRoundOffs.size}"
            )
        }
        items(summary.entries, key = { "detail_owed_${it.id}" }) { entry ->
            val isLinkedSettlement = !PersonalLedgerCalculator.isPrincipal(entry, txMap[entry.linkedTransactionId])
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
                        val pairedGroupRoundOff = linkedTx?.settlementGroupId?.let { groupRoundOffsByGroupId[it] }
                            ?.takeIf { it.id != linkedTx.id }
                        if (pairedGroupRoundOff != null) {
                            SettlementAllocationRecordRow(
                                tx = pairedGroupRoundOff,
                                dateEpochDay = pairedGroupRoundOff.dateEpochDay,
                                appliedPaise = pairedGroupRoundOff.amountPaise,
                                onViewTransaction = {
                                    haptics.click()
                                    onNavigateToOriginalTransaction(pairedGroupRoundOff.id)
                                },
                                onUnlink = null,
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
                val originTx = txMap[entry.sourceTransactionId ?: entry.linkedTransactionId]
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
                        val renderedTxIds = HashSet<Long>()
                        entryAllocations.forEach { alloc ->
                            val allocTx = txMap[alloc.settlementTransactionId]
                            renderedTxIds += alloc.settlementTransactionId
                            SettlementAllocationRecordRow(
                                tx = allocTx,
                                dateEpochDay = alloc.dateEpochDay,
                                appliedPaise = alloc.appliedPaise,
                                onViewTransaction = allocTx?.let { tx ->
                                    { haptics.click(); onNavigateToOriginalTransaction(tx.id) }
                                },
                                onUnlink = if (allocTx == null || (!allocTx.isSettlementRoundoff && allocTx.settlementGroupId.isNullOrBlank())) {
                                    { haptics.selection(); onUnlinkSettlement(alloc.settlementTransactionId) }
                                } else null,
                            )
                            val pairedRoundOff = allocTx?.settlementGroupId?.let { groupRoundOffsByGroupId[it] }
                            if (pairedRoundOff != null && pairedRoundOff.id !in renderedTxIds) {
                                renderedTxIds += pairedRoundOff.id
                                SettlementAllocationRecordRow(
                                    tx = pairedRoundOff,
                                    dateEpochDay = pairedRoundOff.dateEpochDay,
                                    appliedPaise = pairedRoundOff.amountPaise,
                                    onViewTransaction = { haptics.click(); onNavigateToOriginalTransaction(pairedRoundOff.id) },
                                    onUnlink = null,
                                )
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
                            if (!isSettled && !summary.needsReview) {
                                OutlinedButton(
                                    onClick = { haptics.click(); settlingOwed = entry },
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = if (originTx == null) Modifier.weight(1f) else Modifier
                                ) {
                                    Text("Settle")
                                }
                            }
                            if (entry.linkedTransactionId == null && (originTx == null || originTx.isShared)) ActionIcon(Icons.Default.Edit, "Manage entry") {
                                haptics.click()
                                managingOwed = entry
                            }
                        }
                    }
                }
            }
        }
        items(unattachedGroupRoundOffs, key = { "detail_group_roundoff_${it.id}" }) { roundOffTx ->
            val kindLabel = if (roundOffTx.type == TransactionType.EXPENSE) "Expense" else "Income"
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
                                color = MaterialTheme.colorScheme.tertiaryContainer
                            ) {
                                Text(
                                    text = "Round-off · $kindLabel",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            Text(
                                text = roundOffTx.description.ifBlank { SettlementLedgerManager.SETTLEMENT_ROUNDOFF_CATEGORY_NAME },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = money(roundOffTx.amountPaise),
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    Text(
                        text = "Non-cash · ${formatDdMmmYyyy(roundOffTx.dateEpochDay)}",
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = {
                            haptics.click()
                            onNavigateToOriginalTransaction(roundOffTx.id)
                        },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("View Transaction", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(16.dp))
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
            onConfirm = { command ->
                haptics.confirm()
                onConfirmSettlement(command)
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
            target = SettlementTarget.Person(summary.normalizedName),
            personSummary = summary,
            transactions = transactions,
            linkedTransactionIds = linkedTransactionIds,
            onDismiss = { settlingNet = false },
            onConfirm = { command ->
                haptics.confirm()
                onConfirmSettlement(command)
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
    if (confirmingQuickClose && summary.netDirection != null && summary.netAmountPaise in 1L..SettlementLedgerManager.QUICK_CLOSE_MAX_PAISE) {
        val command = remember(summary.normalizedName, summary.netDirection) {
            lazy { SettlementCommand(SettlementTarget.Person(summary.normalizedName), summary.netDirection, 0, null, roundOff = true) }
        }
        QuickCloseConfirmDialog(
            displayName = summary.displayName,
            amountPaise = summary.netAmountPaise,
            isIncoming = summary.netDirection == OwedDirection.OWED_TO_ME,
            onDismiss = { confirmingQuickClose = false },
            onConfirm = {
                haptics.confirm()
                onConfirmSettlement(command.value)
                confirmingQuickClose = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettlementAllocationRecordRow(
    tx: TransactionEntity?,
    dateEpochDay: Long,
    appliedPaise: Long,
    onViewTransaction: (() -> Unit)?,
    onUnlink: (() -> Unit)?,
) {
    val isRoundOff = tx?.isSettlementRoundoff == true
    val containerColor = if (isRoundOff) {
        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    }
    val contentColor = if (isRoundOff) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (isRoundOff) {
                    Surface(
                        shape = RoundedCornerShape(100),
                        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "Round-off",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = contentColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = tx.description.ifBlank { "Settlement round-off" },
                        style = MaterialTheme.typography.labelMedium,
                        color = contentColor,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    val kindLabel = if (tx.type == TransactionType.EXPENSE) "Expense" else "Income"
                    Text(
                        text = "${formatDdMmmYyyy(dateEpochDay)} · $kindLabel ${money(appliedPaise)} · Non-cash",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = contentColor.copy(alpha = 0.85f)
                    )
                } else {
                    val allocLabel = tx?.description?.ifBlank { "Linked transaction" } ?: "Linked settlement"
                    Text(
                        text = "Linked: $allocLabel",
                        style = MaterialTheme.typography.labelMedium,
                        color = contentColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${formatDdMmmYyyy(dateEpochDay)} · Applied ${money(appliedPaise)}",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = contentColor.copy(alpha = 0.85f)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onViewTransaction != null) {
                    TextButton(
                        onClick = onViewTransaction,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) { Text("View") }
                }
                if (onUnlink != null) {
                    TextButton(
                        onClick = onUnlink,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) { Text("Unlink") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QuickCloseConfirmDialog(
    displayName: String,
    amountPaise: Long,
    isIncoming: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val entryTypeLabel = if (isIncoming) "Expense" else "Income"
    val previewNote = SettlementLedgerManager.buildZeroCashWriteOffNote(amountPaise, displayName)
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Round off & close balance?", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isIncoming) {
                        "$displayName owes you ${money(amountPaise)}. Closing with ₹0 received will log:"
                    } else {
                        "You owe $displayName ${money(amountPaise)}. Closing with ₹0 paid will log:"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "$entryTypeLabel ${money(amountPaise)} · ${SettlementLedgerManager.SETTLEMENT_ROUNDOFF_CATEGORY_NAME}",
                            style = MaterialTheme.typography.titleSmall.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = previewNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = "No bank, UPI, or cash wallet balance will change. $displayName's pending balance becomes ₹0.00.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, shapes = ButtonDefaults.shapes()) {
                Text("Round off & Close")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text("Cancel")
            }
        }
    )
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
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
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

internal data class SharedExpensesPeopleStats(
    val txCountByPerson: Map<String, Int>,
    val balanceByPerson: Map<String, Long>,
    val historyPeopleKeys: Set<String>,
)

internal fun computeSharedExpensesPeopleStats(
    transactions: List<TransactionEntity>,
    owed: List<OwedEntity>,
    recurringTransactions: List<RecurringTransactionEntity>,
): SharedExpensesPeopleStats {
    val countsByKey = HashMap<String, Int>()
    val historyKeys = HashSet<String>()
    transactions.forEach { tx ->
        val participantKeys = HashSet<String>()
        val split = SharedExpenseHelper.deserialize(tx.splitDetails)
        split?.participants.orEmpty().forEach { n ->
            PersonalLedgerCalculator.normalizePersonKey(n)
                .takeIf(String::isNotBlank)
                ?.let(participantKeys::add)
        }
        split?.shares?.keys.orEmpty().forEach { n ->
            PersonalLedgerCalculator.normalizePersonKey(n)
                .takeIf(String::isNotBlank)
                ?.let(historyKeys::add)
        }
        tx.sharedWith.split(",").forEach { n ->
            PersonalLedgerCalculator.normalizePersonKey(n)
                .takeIf(String::isNotBlank)
                ?.let(participantKeys::add)
        }
        participantKeys.forEach { key ->
            historyKeys.add(key)
            countsByKey[key] = (countsByKey[key] ?: 0) + 1
        }
    }
    val balanceByKey = HashMap<String, Long>()
    PersonalLedgerCalculator.forDisplay(owed, transactions = transactions).forEach { summary ->
        if (summary.normalizedName.isNotBlank()) {
            historyKeys.add(summary.normalizedName)
            balanceByKey[summary.normalizedName] = summary.netSignedPaise
        }
    }
    recurringTransactions.forEach { rt ->
        rt.sharedWith.split(",").forEach { n ->
            PersonalLedgerCalculator.normalizePersonKey(n)
                .takeIf(String::isNotBlank)
                ?.let(historyKeys::add)
        }
    }
    return SharedExpensesPeopleStats(
        txCountByPerson = countsByKey,
        balanceByPerson = balanceByKey,
        historyPeopleKeys = historyKeys,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SharedExpensesPeopleScreen(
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
        computeSharedExpensesPeopleStats(
            transactions = transactions,
            owed = owed,
            recurringTransactions = recurringTransactions,
        )
    }
    val txCountByPerson = splitStats.txCountByPerson
    val balanceByPerson = splitStats.balanceByPerson
    val historyPeopleKeys = splitStats.historyPeopleKeys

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
            val personKey = PersonalLedgerCalculator.normalizePersonKey(person.name)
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
                                "${if (balance > 0) "Owed to you" else "You owe"}: ${money(abs(balance))}",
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
        val hasHistory = PersonalLedgerCalculator.normalizePersonKey(person.name) in historyPeopleKeys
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
                    val normalizedRename = PersonalLedgerCalculator.normalizePersonKey(renameName)
                    val reserved = normalizedRename == "you" || normalizedRename == "me"
                    val duplicate = people.any {
                        it.id != dialogPerson.id &&
                            PersonalLedgerCalculator.normalizePersonKey(it.name) == normalizedRename
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = renameName, onValueChange = { renameName = it }, label = { Text("Name") }, shape = MaterialTheme.shapes.medium, singleLine = true)
                        if (reserved) Text("Choose a name other than You or Me.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        else if (duplicate) Text("A person with this name already exists.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                } else Text("This person has no historical shared expenses or Ledger records and will be removed.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isRename && renameName.isNotBlank()) onRename(dialogPerson.id, renameName.trim())
                        else if (!isRename) onDelete(dialogPerson.id)
                        editing = null; deleting = null
                    },
                    enabled = !isRename || (
                        renameName.isNotBlank() &&
                            PersonalLedgerCalculator.normalizePersonKey(renameName).let { it != "you" && it != "me" } &&
                            people.none {
                                it.id != dialogPerson.id &&
                                    PersonalLedgerCalculator.normalizePersonKey(it.name) == PersonalLedgerCalculator.normalizePersonKey(renameName)
                            }
                        ),
                    shapes = ButtonDefaults.shapes()
                ) { Text(if (isRename) "Save" else "Delete") }
            },
            dismissButton = { TextButton(onClick = { editing = null; deleting = null }, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoanCard(
    loan: LoanEntity,
    onShowHistory: () -> Unit,
    onEditDetails: () -> Unit,
    onQuickRepay: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val cardInteraction = remember { MutableInteractionSource() }
    val repaid = if (loan.originalPrincipalPaise > 0) ((loan.originalPrincipalPaise - loan.currentOutstandingPaise).toFloat() / loan.originalPrincipalPaise).coerceIn(0f, 1f) else 0f
    val isSettled = loan.currentOutstandingPaise == 0L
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
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    loan.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(100),
                        color = if (isSettled) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            if (isSettled) "Settled" else "${(repaid * 100).toInt()}% Paid",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold).tabular(),
                            color = if (isSettled) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    IconButton(
                        onClick = onEditDetails,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit Loan",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            ExpressiveWavyProgressBar(
                progress = repaid,
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )
            Text(money(loan.currentOutstandingPaise), style = MaterialTheme.typography.titleLarge.tabular(), fontWeight = FontWeight.Bold)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "EMI ${money(loan.emiPaise)}",
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = "Due ${formatDdMmmYyyy(loan.nextDueEpochDay)}",
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                if (!isSettled) {
                    FilledTonalButton(
                        onClick = onQuickRepay,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text("Repay", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoanHistoryDialog(
    loan: LoanEntity,
    repayments: List<LoanRepaymentRecord>,
    accounts: List<AccountEntity>,
    onDismiss: () -> Unit,
    onEditLoan: () -> Unit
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
            TextButton(onClick = { haptics.click(); onEditLoan() }, shapes = ButtonDefaults.shapes()) {
                Text("Edit")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun LoanRepaySheet(
    loan: LoanEntity,
    accounts: List<AccountEntity>,
    onDismiss: () -> Unit,
    onRepay: (Long, Long) -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var repayment by remember(loan.id) { mutableStateOf("") }
    val paymentAccounts = remember(accounts) { accounts.filterNot { it.isCreditCard || it.isSliceAtom } }
    var selectedAccountIndex by remember(paymentAccounts) { mutableIntStateOf(0) }
    var accountMenuExpanded by remember { mutableStateOf(false) }
    val selectedAccount = paymentAccounts.getOrNull(selectedAccountIndex)
    val repaymentPaise = (parsePaise(repayment) ?: 0L).coerceAtMost(loan.currentOutstandingPaise)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraExtraLarge,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Record Repayment",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = loan.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { haptics.click(); onDismiss() }) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            OutlinedTextField(
                value = repayment,
                onValueChange = { repayment = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Principal repayment", maxLines = 1, softWrap = false) },
                prefix = { Text("₹") },
                placeholder = { if (loan.emiPaise > 0) Text("EMI: ${formatPaiseInput(loan.emiPaise)}") },
                trailingIcon = if (loan.emiPaise > 0L && loan.currentOutstandingPaise > 0L && repayment.isBlank()) {
                    {
                        TextButton(
                            onClick = {
                                haptics.selection()
                                repayment = formatPaiseInput(loan.emiPaise.coerceAtMost(loan.currentOutstandingPaise))
                            }
                        ) {
                            Text("Use EMI")
                        }
                    }
                } else null,
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
            )

            if (paymentAccounts.isNotEmpty()) {
                Box(Modifier.fillMaxWidth()) {
                    ExpressiveSelectionField(
                        label = "Pay from",
                        value = selectedAccount?.name ?: "Select account",
                        expanded = accountMenuExpanded,
                        onClick = { accountMenuExpanded = true },
                    )
                    DropdownMenu(
                        expanded = accountMenuExpanded,
                        onDismissRequest = { accountMenuExpanded = false },
                    ) {
                        paymentAccounts.forEachIndexed { index, acc ->
                            DropdownMenuItem(
                                text = { Text("${acc.name} (${money(acc.balancePaise)})") },
                                onClick = {
                                    haptics.selection()
                                    selectedAccountIndex = index
                                    accountMenuExpanded = false
                                },
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "Add a non-credit-card account to record a repayment.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = "Outstanding: ${money(loan.currentOutstandingPaise)} · Paid: ${money(loan.principalPaidPaise)}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall.tabular(),
            )

            Button(
                onClick = {
                    selectedAccount?.let { acc ->
                        if (repaymentPaise > 0L) {
                            onRepay(acc.id, repaymentPaise)
                        }
                    }
                },
                enabled = repaymentPaise > 0L && selectedAccount != null && loan.currentOutstandingPaise > 0L,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text(
                    text = if (repaymentPaise > 0L) "Pay ${money(repaymentPaise)}" else "Pay",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun EditLoanScreen(
    loan: LoanEntity,
    onBack: () -> Unit,
    onSave: (LoanEntity) -> Unit,
    onDelete: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    var name by remember(loan.id) { mutableStateOf(loan.name) }
    var principalText by remember(loan.id) { mutableStateOf(formatPaiseInput(loan.originalPrincipalPaise)) }
    var paidText by remember(loan.id) { mutableStateOf(formatPaiseInput(loan.principalPaidPaise)) }
    var outstandingText by remember(loan.id) { mutableStateOf(formatPaiseInput(loan.currentOutstandingPaise)) }
    var interestRateText by remember(loan.id) { mutableStateOf(formatPaiseInput(loan.interestRateBps.toLong())) }
    var emiText by remember(loan.id) { mutableStateOf(formatPaiseInput(loan.emiPaise)) }
    var tenureText by remember(loan.id) { mutableStateOf(loan.remainingTenureMonths.toString()) }
    var interestPaidText by remember(loan.id) { mutableStateOf(formatPaiseInput(loan.interestPaidPaise)) }
    var dueEpochDay by remember(loan.id) { mutableLongStateOf(loan.nextDueEpochDay) }
    var includeInNetWorth by remember(loan.id) { mutableStateOf(loan.includeInNetWorth) }
    var showDatePicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val parsedPrincipal = parsePaise(principalText)
    val parsedPaid = parsePaise(paidText)
    val parsedOutstanding = parsePaise(outstandingText)
    val parsedInterestBps = if (interestRateText.isBlank()) 0 else parsePercentBps(interestRateText)
    val parsedEmi = parsePaise(emiText)
    val parsedTenure = tenureText.toIntOrNull() ?: -1
    val parsedInterestPaid = parsePaise(interestPaidText)

    val editValidationError = when {
        name.trim().isBlank() -> "Enter a loan name."
        parsedPrincipal == null || parsedPaid == null || parsedOutstanding == null ||
            parsedInterestBps == null || parsedEmi == null || parsedInterestPaid == null ->
            "Enter amounts and interest within the supported range."
        parsedPrincipal <= 0L -> "Total principal must be greater than ₹0.00."
        parsedPaid < 0L -> "Paid principal cannot be negative."
        parsedPaid > parsedPrincipal -> "Paid principal cannot exceed total principal."
        parsedOutstanding < 0L -> "Outstanding principal cannot be negative."
        parsedPrincipal - parsedPaid != parsedOutstanding -> "Total principal must equal Paid + Outstanding."
        interestRateText.trim().startsWith("-") || parsedInterestBps < 0 -> "Interest rate cannot be negative."
        parsedEmi < 0L -> "EMI cannot be negative."
        tenureText.isBlank() || parsedTenure < 0 -> "Enter a valid non-negative tenure in months."
        parsedInterestPaid < 0L -> "Interest paid cannot be negative."
        else -> null
    }
    val canSaveDetails = editValidationError == null

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Delete loan?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    "Remove \"${loan.name}\" from Loans? Previously recorded repayment transactions will remain in Transactions.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        haptics.reject()
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { haptics.click(); confirmDelete = false },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Edit Loan",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { haptics.click(); onBack() }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { haptics.click(); confirmDelete = true }) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = "Delete loan",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Button(
                    onClick = {
                        haptics.confirm()
                        onSave(
                            loan.copy(
                                name = name.trim(),
                                originalPrincipalPaise = requireNotNull(parsedPrincipal),
                                currentOutstandingPaise = requireNotNull(parsedPrincipal) - requireNotNull(parsedPaid),
                                interestRateBps = requireNotNull(parsedInterestBps),
                                emiPaise = requireNotNull(parsedEmi),
                                nextDueEpochDay = dueEpochDay,
                                remainingTenureMonths = parsedTenure.coerceAtLeast(0),
                                principalPaidPaise = requireNotNull(parsedPaid),
                                interestPaidPaise = requireNotNull(parsedInterestPaid),
                                includeInNetWorth = includeInNetWorth,
                            )
                        )
                    },
                    enabled = canSaveDetails,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .height(52.dp),
                ) {
                    Text(
                        text = "Save Changes",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveSettingsSectionHeader("Details")
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Loan name", maxLines = 1, softWrap = false) },
                shape = MaterialTheme.shapes.medium,
                singleLine = true,
            )
            ExpressiveSelectionField(
                label = "Next due date",
                value = formatDdMmmYyyy(dueEpochDay),
                onClick = { showDatePicker = true },
                leadingIcon = Icons.Rounded.CalendarToday,
                leadingTint = MaterialTheme.colorScheme.primary,
                trailingIcon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            )

            ExpressiveSettingsSectionHeader("Balance")
            OutlinedTextField(
                value = principalText,
                onValueChange = { next ->
                    principalText = next
                    val nextPrincipal = parsePaise(next)
                    val currentPaid = parsePaise(paidText)
                    if (nextPrincipal != null && currentPaid != null && nextPrincipal >= 0L && currentPaid >= 0L && nextPrincipal >= currentPaid) {
                        outstandingText = formatPaiseInput(nextPrincipal - currentPaid)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Total principal", maxLines = 1, softWrap = false) },
                prefix = { Text("₹") },
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = paidText,
                    onValueChange = { next ->
                        paidText = next
                        val nextPaid = parsePaise(next)
                        val currentPrincipal = parsePaise(principalText)
                        if (currentPrincipal != null && nextPaid != null && currentPrincipal >= 0L && nextPaid >= 0L) {
                            outstandingText = formatPaiseInput((currentPrincipal - nextPaid).coerceAtLeast(0L))
                        }
                    },
                    modifier = Modifier.weight(1f),
                    label = { Text("Paid so far", maxLines = 1, softWrap = false) },
                    prefix = { Text("₹") },
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = outstandingText,
                    onValueChange = { next ->
                        outstandingText = next
                        val nextOut = parsePaise(next)
                        val currentPrincipal = parsePaise(principalText)
                        if (currentPrincipal != null && nextOut != null && currentPrincipal >= 0L && nextOut >= 0L) {
                            paidText = formatPaiseInput((currentPrincipal - nextOut).coerceAtLeast(0L))
                        }
                    },
                    modifier = Modifier.weight(1f),
                    label = { Text("Outstanding", maxLines = 1, softWrap = false) },
                    prefix = { Text("₹") },
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            }

            ExpressiveSettingsSectionHeader("Terms")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = emiText,
                    onValueChange = { emiText = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("EMI", maxLines = 1, softWrap = false) },
                    prefix = { Text("₹") },
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = tenureText,
                    onValueChange = { tenureText = it.filter(Char::isDigit) },
                    modifier = Modifier.weight(1f),
                    label = { Text("Tenure (mo)", maxLines = 1, softWrap = false) },
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = interestRateText,
                    onValueChange = { interestRateText = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("Interest (%)", maxLines = 1, softWrap = false) },
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = interestPaidText,
                    onValueChange = { interestPaidText = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("Interest paid", maxLines = 1, softWrap = false) },
                    prefix = { Text("₹") },
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            }

            ExpressiveSettingsSectionHeader("Settings")
            val switchInteraction = remember { MutableInteractionSource() }
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .toggleable(
                        value = includeInNetWorth,
                        interactionSource = switchInteraction,
                        indication = LocalIndication.current,
                        role = Role.Switch,
                        onValueChange = {
                            haptics.selection()
                            includeInNetWorth = it
                        },
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Include in net worth",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                    )
                    Switch(
                        checked = includeInNetWorth,
                        onCheckedChange = null,
                    )
                }
            }
            Text(
                text = "Updates loan details only. Existing transactions and account balances will not change.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            if (editValidationError != null) {
                Text(
                    text = editValidationError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = LocalDate.ofEpochDay(dueEpochDay).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.confirm()
                        pickerState.selectedDateMillis?.let {
                            dueEpochDay = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                        }
                        showDatePicker = false
                    }
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OwedManageDialog(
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

@Composable
private fun SettleOwedDialog(
    owed: OwedEntity,
    accounts: List<AccountEntity> = emptyList(),
    personSummary: PersonLedgerSummary? = null,
    transactions: List<TransactionEntity> = emptyList(),
    linkedTransactionIds: Set<Long> = emptySet(),
    onDismiss: () -> Unit,
    onConfirm: (SettlementCommand) -> Unit,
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
        target = SettlementTarget.Owed(owed.id),
        personSummary = personSummary,
        transactions = transactions,
        linkedTransactionIds = linkedTransactionIds,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
        onLinkExisting = onLinkExisting,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettleBalanceBottomSheet(
    title: String,
    subtitle: String,
    maxAmountPaise: Long,
    isIncoming: Boolean,
    accounts: List<AccountEntity>,
    target: SettlementTarget,
    personSummary: PersonLedgerSummary? = null,
    transactions: List<TransactionEntity> = emptyList(),
    linkedTransactionIds: Set<Long> = emptySet(),
    onDismiss: () -> Unit,
    onConfirm: (SettlementCommand) -> Unit,
    onLinkExisting: ((Long) -> Unit)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val canLinkExisting = onLinkExisting != null && personSummary != null && personSummary.netDirection != null
    var activeTab by remember(target) { mutableStateOf(SettleUpTab.RECORD_NEW) }

    val eligibleAccounts = remember(accounts, isIncoming) {
        if (isIncoming) accounts.filterNot { it.isSliceAtom }
        else accounts.filterNot { it.isCreditCard || it.isSliceAtom }
    }
    var selectedAccountIndex by remember(eligibleAccounts) { mutableIntStateOf(0) }
    var accountMenuExpanded by remember { mutableStateOf(false) }
    val selectedAccount = eligibleAccounts.getOrNull(selectedAccountIndex)

    // The sheet owns one confirmation. Freeze the day and details on the first dispatch.
    var submitted by remember(target) { mutableStateOf<SettlementCommand?>(null) }
    var amountText by remember(target) { mutableStateOf(formatPaiseInput(maxAmountPaise)) }
    var roundOffEnabled by remember(target) { mutableStateOf(false) }
    val enteredPaise = parsePaise(amountText) ?: 0L
    val roundOffUi = SettlementRoundOffPolicy.computeSettleUpUiState(
        pendingPaise = maxAmountPaise,
        enteredPaise = enteredPaise,
        userToggleEnabled = roundOffEnabled,
        isIncoming = isIncoming,
    )
    val diffPaise = roundOffUi.diffPaise
    val differsFromPending = roundOffUi.differsFromPending
    val isOverpayment = roundOffUi.isOverpayment
    val effectiveRoundOff = roundOffUi.effectiveToggleEnabled
    val isToggleLocked = roundOffUi.isToggleLocked
    val isSmallDiffSuggestion = roundOffUi.isSmallDiffSuggested
    val isLargeGapWarning = roundOffUi.showLargeGapWarning
    val isRoundOffExpense = roundOffUi.isRoundOffExpense
    val canConfirmRecordNew = enteredPaise > 0L && selectedAccount != null

    var searchQuery by remember(target) { mutableStateOf("") }
    var selectedTxId by remember(target) { mutableStateOf<Long?>(null) }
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = LocalTextStyle.current.copy(textAlign = TextAlign.Start),
                    label = { Text(if (isIncoming) "Amount received (₹)" else "Amount paid (₹)") },
                    supportingText = { Text("Exact pending balance: ${money(maxAmountPaise)}") },
                    trailingIcon = if (enteredPaise != maxAmountPaise) {
                        {
                            TextButton(
                                onClick = {
                                    haptics.selection()
                                    amountText = formatPaiseInput(maxAmountPaise)
                                    roundOffEnabled = false
                                }
                            ) {
                                Text("Exact")
                            }
                        }
                    } else null,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )

                AnimatedVisibility(
                    visible = differsFromPending,
                    enter = SpendTrackMotion.expandEnter(reducedMotion),
                    exit = SpendTrackMotion.expandExit(reducedMotion),
                ) {
                    val toggleCardBg = when {
                        isSmallDiffSuggestion -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                        else -> MaterialTheme.colorScheme.surfaceContainerLow
                    }
                    val toggleBorder = if (isSmallDiffSuggestion) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                    } else null
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = toggleCardBg),
                        border = toggleBorder
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isToggleLocked) {
                                        haptics.selection()
                                        roundOffEnabled = !roundOffEnabled
                                    },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (isToggleLocked) {
                                        Surface(
                                            shape = RoundedCornerShape(100),
                                            color = MaterialTheme.colorScheme.tertiaryContainer
                                        ) {
                                            Text(
                                                text = "Auto-enabled · Overpayment",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    } else if (isSmallDiffSuggestion) {
                                        Surface(
                                            shape = RoundedCornerShape(100),
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = "Suggested · Small difference",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = "Mark as fully settled (round off ${money(diffPaise)})",
                                        style = MaterialTheme.typography.titleSmall.tabular(),
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Switch(
                                    checked = effectiveRoundOff,
                                    enabled = !isToggleLocked,
                                    onCheckedChange = {
                                        if (!isToggleLocked) {
                                            haptics.selection()
                                            roundOffEnabled = it
                                        }
                                    }
                                )
                            }

                            if (effectiveRoundOff) {
                                val roundOffKind = if (isRoundOffExpense) "Expense" else "Income"
                                val accountLabel = selectedAccount?.name ?: "Account"
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Logs ${formatIndianTrimmedMoney(enteredPaise)} to $accountLabel + ${formatIndianTrimmedMoney(diffPaise)} $roundOffKind (${SettlementLedgerManager.SETTLEMENT_ROUNDOFF_CATEGORY_NAME}). Balance becomes ₹0.",
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                                if (isLargeGapWarning) {
                                    Surface(
                                        shape = MaterialTheme.shapes.medium,
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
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
                                                text = "Large difference (${money(diffPaise)}): verify you intend to write off this full balance rather than record a partial settlement.",
                                                style = MaterialTheme.typography.bodySmall.tabular(),
                                                color = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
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
                        val account = selectedAccount
                        if (enteredPaise > 0L && account != null) {
                            haptics.confirm()
                            val command = submitted ?: SettlementCommand(
                                target = target,
                                direction = if (isIncoming) OwedDirection.OWED_TO_ME else OwedDirection.I_OWE,
                                amountPaise = enteredPaise,
                                accountId = account.id,
                                roundOff = differsFromPending && effectiveRoundOff,
                            ).also { submitted = it }
                            onConfirm(command)
                        }
                    },
                    enabled = canConfirmRecordNew,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text(
                        if (differsFromPending && effectiveRoundOff) {
                            "Confirm & Round off (${money(enteredPaise)})"
                        } else {
                            "Confirm (${money(enteredPaise)})"
                        }
                    )
                }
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
@Composable
internal fun LoanOwedActionDialog(onLoan: () -> Unit, onOwed: () -> Unit, onDismiss: () -> Unit) {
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
@Composable
private fun ExpressiveActionCard(title: String, detail: String, onClick: () -> Unit) {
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
@Composable
internal fun AddLoanScreen(onBack: () -> Unit, onSave: (LoanEntity) -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    var name by remember { mutableStateOf("") }
    var principal by remember { mutableStateOf("") }
    var outstanding by remember { mutableStateOf("") }
    var interest by remember { mutableStateOf("") }
    var emi by remember { mutableStateOf("") }
    var tenure by remember { mutableStateOf("") }
    var includeNetWorth by remember { mutableStateOf(true) }
    var dueEpochDay by remember { mutableLongStateOf(LocalDate.now().plusMonths(1).toEpochDay()) }
    var showDatePicker by remember { mutableStateOf(false) }
    val principalPaise = parsePaise(principal)
    val outstandingPaise = parsePaise(outstanding)
    val emiPaise = parsePaise(emi)
    val rateBps = parsePercentBps(interest)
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
            onClick = {
                haptics.confirm()
                onSave(
                    LoanEntity(
                        name = name.trim(),
                        originalPrincipalPaise = requireNotNull(principalPaise),
                        currentOutstandingPaise = requireNotNull(outstandingPaise),
                        interestRateBps = requireNotNull(rateBps),
                        emiPaise = requireNotNull(emiPaise),
                        nextDueEpochDay = dueEpochDay,
                        remainingTenureMonths = tenure.toIntOrNull() ?: 0,
                        principalPaidPaise = (requireNotNull(principalPaise) - requireNotNull(outstandingPaise)).coerceAtLeast(0),
                        interestPaidPaise = 0,
                        includeInNetWorth = includeNetWorth
                    )
                )
            },
            enabled = name.isNotBlank() && principalPaise != null && principalPaise > 0L &&
                outstandingPaise != null && outstandingPaise >= 0L && emiPaise != null && rateBps != null,
            shapes = ButtonDefaults.shapes(),
            interactionSource = saveInteraction,
            modifier = Modifier.fillMaxWidth().height(52.dp).pressScale(saveInteraction)
        ) { Text("Save Loan") }
    }
    if (showDatePicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = LocalDate.ofEpochDay(dueEpochDay).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(onDismissRequest = { showDatePicker = false }, confirmButton = { TextButton({ haptics.confirm(); pickerState.selectedDateMillis?.let { dueEpochDay = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() }; showDatePicker = false }) { Text("OK") } }, dismissButton = { TextButton({ showDatePicker = false }) { Text("Cancel") } }) { DatePicker(state = pickerState) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AddOwedScreen(people: List<PersonEntity>, onBack: () -> Unit, onSave: (OwedEntity) -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    var person by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var owesMe by remember { mutableStateOf(true) }
    var personMenu by remember { mutableStateOf(false) }
    val paise = parsePaise(amount) ?: 0L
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
