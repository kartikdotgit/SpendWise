package com.spendtrack.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.data.repository.SettlementCommand
import com.spendtrack.app.data.repository.SettlementTarget
import com.spendtrack.app.data.repository.SettlementLedgerManager
import com.spendtrack.app.data.repository.SettlementRoundOffPolicy
import com.spendtrack.app.domain.PersonLedgerSummary
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.domain.SettlementTransactionMatcher
import com.spendtrack.app.domain.formatIndianTrimmedMoney
import com.spendtrack.app.domain.formatMaskedTransactionTitle
import com.spendtrack.app.domain.formatMaskedZeroCashWriteOffNote
import com.spendtrack.app.domain.formatPaiseInput
import com.spendtrack.app.domain.money
import com.spendtrack.app.domain.parsePaise
import com.spendtrack.app.domain.parsePercentBps
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveConfirmationDialog
import com.spendtrack.app.ui.components.ExpressiveDialogShape
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveSectionTitle
import com.spendtrack.app.ui.components.ExpressiveSettingsSectionHeader
import com.spendtrack.app.ui.components.ExpressiveSwitch
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.components.SearchableOptionBottomSheet
import com.spendtrack.app.ui.components.SearchableSheetOption
import com.spendtrack.app.ui.components.SpendTrackHeroAmountCard
import com.spendtrack.app.ui.components.SpendTrackTonalConnectedSelector
import com.spendtrack.app.ui.components.SpendTrackTonalDateField
import com.spendtrack.app.ui.components.SpendTrackTonalSelectionField
import com.spendtrack.app.ui.components.SpendTrackTonalSwitchCard
import com.spendtrack.app.ui.components.SpendTrackTonalTextField
import com.spendtrack.app.ui.components.spendTrackTonalBorder
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.formatDate
import com.spendtrack.app.ui.formatDdMmmYyyy
import com.spendtrack.app.ui.formatEpochDate
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.ledger.LedgerBalanceHero
import com.spendtrack.app.ui.ledger.LedgerCardShape
import com.spendtrack.app.ui.ledger.LedgerExpressiveModalSheet
import com.spendtrack.app.ui.ledger.LedgerFormScaffold
import com.spendtrack.app.ui.ledger.LedgerHeroShape
import com.spendtrack.app.ui.ledger.LedgerInputShape
import com.spendtrack.app.ui.ledger.LedgerResponsiveFieldPair
import com.spendtrack.app.ui.ledger.LoanCarouselSection
import com.spendtrack.app.ui.ledger.LoanRepaymentHistoryCalculator
import com.spendtrack.app.ui.ledger.LoanRepaymentRecord
import com.spendtrack.app.ui.ledger.PersonLedgerContactCard
import com.spendtrack.app.ui.ledger.SettlementMaterialContext
import com.spendtrack.app.ui.ledger.SettlementRetryTokenCache
import com.spendtrack.app.ui.ledger.SettlementSheetTab
import com.spendtrack.app.ui.ledger.SettlementSubmissionFingerprint
import com.spendtrack.app.ui.ledger.detectSettlementMeaningChanges
import com.spendtrack.app.ui.ledger.formatLedgerAmount
import com.spendtrack.app.ui.ledger.formatPersonLedgerStatus
import com.spendtrack.app.ui.ledger.resolveBoundAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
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
    onModalVisibilityChange: (Boolean) -> Unit = {},
    amountsHiddenOverride: Boolean? = null,
    onRepayLoanResult: (suspend (Long, Long, Long) -> Result<Unit>)? = null,
    onSquareOffPersonResult: (suspend (String) -> Result<Unit>)? = null,
) {
    val context = LocalContext.current
    val observedHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val amountsHidden = amountsHiddenOverride ?: observedHidden
    val haptics = rememberSpendTrackHaptics()
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotionEnabled()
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
    var repayingLoanId by remember { mutableStateOf<Long?>(null) }
    var historyLoanId by remember { mutableStateOf<Long?>(null) }
    var squaringOffPersonKey by remember { mutableStateOf<String?>(null) }
    val repayingLoan = repayingLoanId?.let { id -> loans.firstOrNull { it.id == id } }
    val historyLoan = historyLoanId?.let { id -> loans.firstOrNull { it.id == id } }
    val squaringOffSummary = squaringOffPersonKey?.let { key ->
        personSummaries.firstOrNull { it.normalizedName == key }
    }
    val hasModalOpen = repayingLoanId != null || historyLoanId != null || squaringOffPersonKey != null
    LaunchedEffect(hasModalOpen) {
        onModalVisibilityChange(hasModalOpen)
    }
    DisposableEffect(Unit) {
        onDispose { onModalVisibilityChange(false) }
    }
    LaunchedEffect(loans) {
        repayingLoanId?.let { id -> if (loans.none { it.id == id }) repayingLoanId = null }
        historyLoanId?.let { id -> if (loans.none { it.id == id }) historyLoanId = null }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("LedgerLazyColumn"),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item(key = "ledger_header", contentType = "ledger_header") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 12.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        coroutineScope.launch {
                            if (reducedMotion) listState.scrollToItem(0) else listState.animateScrollToItem(0)
                        }
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Ledger",
                    style = MaterialTheme.typography.headlineMedium,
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
        item(key = "ledger_balance_hero", contentType = "ledger_balance_hero") {
            LedgerBalanceHero(
                owedToMePaise = totals?.first,
                iOwePaise = totals?.second,
                amountsHidden = amountsHidden,
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp),
            )
        }
        item(key = "ledger_loans_header", contentType = "ledger_section_title") {
            ExpressiveSectionTitle(
                title = "Loans",
                badgeText = if (loans.isNotEmpty()) "${loans.size}" else null,
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 8.dp),
            )
        }
        if (loans.isEmpty()) {
            item(key = "ledger_loans_empty", contentType = "ledger_empty_card") {
                ExpressiveEmptyStateCard(
                    title = "No loans tracked yet",
                    message = "Tap + to add a loan.",
                    icon = Icons.Rounded.AccountBalance,
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 14.dp),
                )
            }
        } else {
            item(key = "ledger_loans_carousel", contentType = "ledger_loans_carousel") {
                LoanCarouselSection(
                    loans = loans,
                    amountsHidden = amountsHidden,
                    onShowHistory = { historyLoanId = it.id },
                    onEditDetails = onEditLoan,
                    onQuickRepay = { repayingLoanId = it.id },
                    modifier = Modifier.padding(bottom = 14.dp),
                )
            }
        }
        item(key = "ledger_personal_header", contentType = "ledger_section_title") {
            ExpressiveSectionTitle(
                title = "Personal Ledger",
                badgeText = if (visiblePersonSummaries.isNotEmpty()) "${visiblePersonSummaries.size}" else null,
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 8.dp),
            )
        }
        if (visiblePersonSummaries.isEmpty()) {
            item(key = "ledger_personal_empty", contentType = "ledger_empty_card") {
                ExpressiveEmptyStateCard(
                    title = "No Personal Ledger Entries",
                    message = "Tap + to log money owed to you or by you.",
                    icon = Icons.Outlined.People,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
        } else {
            itemsIndexed(
                items = visiblePersonSummaries,
                key = { _, summary -> "person_${summary.normalizedName}" },
                contentType = { _, _ -> "ledger_person_card" },
            ) { index, summary ->
                val statusLabel = formatPersonLedgerStatus(summary, amountsHidden)
                PersonLedgerContactCard(
                    summary = summary,
                    statusText = statusLabel,
                    amountsHidden = amountsHidden,
                    index = index,
                    totalCount = visiblePersonSummaries.size,
                    onClick = { haptics.click(); onOpenPersonLedger(summary.normalizedName) },
                    onSquareOffClick = if (summary.canSquareOff) {
                        { haptics.click(); squaringOffPersonKey = summary.normalizedName }
                    } else null,
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .padding(bottom = if (index < visiblePersonSummaries.lastIndex) 3.dp else 0.dp)
                        .testTag("PersonLedgerCard_${summary.normalizedName}"),
                )
            }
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
            amountsHidden = amountsHidden,
            onDismiss = { historyLoanId = null },
            onEditLoan = {
                historyLoanId = null
                onEditLoan(selectedLoan)
            }
        )
    }
    repayingLoan?.let { loan ->
        val effectiveRepayResult: suspend (Long, Long) -> Result<Unit> =
            onRepayLoanResult?.let { fn ->
                { accId, amt -> fn(loan.id, accId, amt) }
            } ?: { accId, amt -> runCatching { onRepayLoan(loan.id, accId, amt) } }
        LoanRepaySheet(
            loan = loan,
            accounts = accounts,
            amountsHidden = amountsHidden,
            onDismiss = { repayingLoanId = null },
            onRepay = { accId, amt ->
                val result = effectiveRepayResult(accId, amt)
                if (result.isSuccess) {
                    haptics.confirm()
                    repayingLoanId = null
                }
                result
            },
        )
    }
    squaringOffSummary?.let { target ->
        val effectiveSquareOffResult: suspend (String) -> Result<Unit> =
            onSquareOffPersonResult ?: { key -> runCatching { onSquareOffPerson(key) } }
        SquareOffConfirmDialog(
            displayName = target.displayName,
            amountPaise = target.pendingOwedToMePaise,
            canSquareOff = target.canSquareOff,
            amountsHidden = amountsHidden,
            onDismiss = { squaringOffPersonKey = null },
            onConfirm = {
                val result = effectiveSquareOffResult(target.normalizedName)
                if (result.isSuccess) {
                    haptics.confirm()
                    squaringOffPersonKey = null
                }
                result
            },
        )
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
    onNavigateToOriginalTransaction: (Long) -> Unit,
    amountsHiddenOverride: Boolean? = null,
    onConfirmSettlementResult: (suspend (SettlementCommand) -> Result<Unit>)? = null,
    onLinkExistingTransactionResult: (suspend (Long, Long) -> Result<Unit>)? = null,
    onSquareOffPersonResult: (suspend (String) -> Result<Unit>)? = null,
) {
    val context = LocalContext.current
    val observedHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val amountsHidden = amountsHiddenOverride ?: observedHidden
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
    var settlingOwedId by remember { mutableStateOf<Long?>(null) }
    var settlingOwedBaseline by remember { mutableStateOf<OwedEntity?>(null) }
    var settlingNet by remember { mutableStateOf(false) }
    var confirmingSquareOff by remember { mutableStateOf(false) }
    var confirmingQuickClose by remember { mutableStateOf(false) }
    val effectiveConfirmSettlementResult: suspend (SettlementCommand) -> Result<Unit> =
        onConfirmSettlementResult ?: { cmd -> runCatching { onConfirmSettlement(cmd) } }
    val effectiveLinkExistingResult: suspend (Long, Long) -> Result<Unit> =
        onLinkExistingTransactionResult ?: { txId, targetPersonId ->
            runCatching { onLinkExistingTransaction(txId, targetPersonId) }
        }
    val effectiveSquareOffResult: suspend (String) -> Result<Unit> =
        onSquareOffPersonResult ?: { key -> runCatching { onSquareOffPerson(key) } }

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
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
            .testTag("PersonLedgerDetailList"),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding + 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "detail_header") {
            ExpressiveScreenHeader(
                title = summary.displayName,
                subtitle = "Personal Ledger",
                onBack = onBack,
                enforceMinTouchTargets = true,
            )
        }
        item(key = "detail_hero") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("PersonDetailHeroCard"),
                shape = LedgerHeroShape,
                colors = CardDefaults.cardColors(containerColor = heroContainer),
                border = spendTrackTonalBorder(),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(netTitle, style = MaterialTheme.typography.titleMedium, color = heroContent)
                    Text(
                        if (summary.needsReview) "Unavailable" else formatLedgerAmount(summary.netAmountPaise, amountsHidden),
                        style = MaterialTheme.typography.headlineMedium.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = heroContent
                    )
                    Text(
                        if (summary.needsReview) {
                            "This balance exceeds the supported range. Review the original entries."
                        } else if (summary.canSquareOff) {
                            "Equal pending balances (${formatLedgerAmount(summary.pendingOwedToMePaise, amountsHidden)} each way) · ${summary.pendingEntryCount} pending · ${summary.settledEntryCount} settled"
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .defaultMinSize(minHeight = 48.dp)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Square Off Balances")
                        }
                    } else if (summary.netAmountPaise > 0L) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { haptics.click(); settlingNet = true },
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (amountsHidden) "Settle Up"
                                    else "Settle Up (${money(summary.netAmountPaise)})"
                                )
                            }
                            if (summary.netAmountPaise in 1L..SettlementLedgerManager.QUICK_CLOSE_MAX_PAISE) {
                                FilledTonalButton(
                                    onClick = { haptics.click(); confirmingQuickClose = true },
                                    shapes = ButtonDefaults.shapes(),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Round off & Close")
                                }
                            }
                        }
                    } else {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                            modifier = Modifier.padding(top = 2.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "No pending balance",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
        item(key = "detail_records_header") {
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
                    shape = LedgerCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = spendTrackTonalBorder(),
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
                                    shape = CircleShape,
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
                                    text = linkedTx?.let {
                                        formatMaskedTransactionTitle(
                                            transaction = it,
                                            amountsHidden = amountsHidden,
                                            linkedPersonName = entry.personName,
                                            fallback = entry.note.ifBlank { "Linked settlement" },
                                        )
                                    } ?: entry.note.ifBlank { "Linked settlement" },
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = formatLedgerAmount(entry.amountPaise, amountsHidden),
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
                                amountsHidden = amountsHidden,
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
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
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
                                    modifier = (if (linkedTx == null) Modifier.weight(1f) else Modifier)
                                        .defaultMinSize(minHeight = 48.dp)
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
                    shape = LedgerCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = spendTrackTonalBorder(),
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
                                Surface(shape = CircleShape, color = badgeBg) {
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
                                    entry.note.ifBlank {
                                        originTx?.let {
                                            formatMaskedTransactionTitle(
                                                transaction = it,
                                                amountsHidden = amountsHidden,
                                                linkedPersonName = entry.personName,
                                                fallback = "Shared entry",
                                            )
                                        } ?: "Ledger entry"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                formatLedgerAmount(entry.amountPaise, amountsHidden),
                                style = MaterialTheme.typography.titleMedium.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = if (isSettled) MaterialTheme.colorScheme.onSurfaceVariant else badgeFg
                            )
                        }
                        if (entry.originalAmountPaise > 0L || entry.repaidAmountPaise > 0L) {
                            val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise
                            Text(
                                "Original: ${formatLedgerAmount(orig, amountsHidden)} · Settled: ${formatLedgerAmount(entry.repaidAmountPaise, amountsHidden)}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (originTx != null) {
                            val originTitle = formatMaskedTransactionTitle(
                                transaction = originTx,
                                amountsHidden = amountsHidden,
                                linkedPersonName = entry.personName,
                                fallback = "Transaction",
                            )
                            Text(
                                "Source tx: $originTitle · ${formatDate(originTx.dateEpochDay)} · ${formatLedgerAmount(originTx.amountPaise, amountsHidden)}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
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
                                amountsHidden = amountsHidden,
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
                                    amountsHidden = amountsHidden,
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
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("View Original", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.width(4.dp))
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                            }
                            if (!isSettled && !summary.needsReview) {
                                OutlinedButton(
                                    onClick = {
                                        haptics.click()
                                        settlingOwedId = entry.id
                                        settlingOwedBaseline = entry
                                    },
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = (if (originTx == null) Modifier.weight(1f) else Modifier)
                                        .defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Settle")
                                }
                            }
                            if (entry.linkedTransactionId == null && (originTx == null || originTx.isShared)) {
                                FilledTonalIconButton(
                                    onClick = {
                                        haptics.click()
                                        managingOwed = entry
                                    },
                                    shapes = IconButtonDefaults.shapes(),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = "Manage entry")
                                }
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
                shape = LedgerCardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = spendTrackTonalBorder(),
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
                                shape = CircleShape,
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
                                text = formatMaskedTransactionTitle(
                                    transaction = roundOffTx,
                                    amountsHidden = amountsHidden,
                                    linkedPersonName = summary.displayName,
                                    fallback = SettlementLedgerManager.SETTLEMENT_ROUNDOFF_CATEGORY_NAME,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = formatLedgerAmount(roundOffTx.amountPaise, amountsHidden),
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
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
            amountsHidden = amountsHidden,
            onDismiss = { managingOwed = null },
            onSave = { onUpdateOwed(it); managingOwed = null },
            onDelete = { onDeleteOwed(entry); managingOwed = null },
            onOpenSettle = {
                val target = entry
                managingOwed = null
                settlingOwedBaseline = target
                settlingOwedId = target.id
            }
        )
    }
    settlingOwedId?.let { activeOwedId ->
        val liveEntry = owedEntries.firstOrNull { it.id == activeOwedId }
        val entryForSheet = liveEntry ?: settlingOwedBaseline
        if (entryForSheet != null) {
            val resolvedPersonId = personId
            val canLinkForSingleEntry = resolvedPersonId != null && summary.netDirection == entryForSheet.direction && summary.netAmountPaise > 0L
            SettleOwedDialog(
                owed = entryForSheet,
                targetRemoved = liveEntry == null || liveEntry.amountPaise <= 0L,
                accounts = accounts,
                amountsHidden = amountsHidden,
                personSummary = if (canLinkForSingleEntry) summary else null,
                transactions = transactions,
                linkedTransactionIds = linkedTransactionIds,
                onDismiss = {
                    settlingOwedId = null
                    settlingOwedBaseline = null
                },
                onConfirm = { command ->
                    val result = effectiveConfirmSettlementResult(command)
                    if (result.isSuccess) {
                        haptics.confirm()
                        settlingOwedId = null
                        settlingOwedBaseline = null
                    }
                    result
                },
                onLinkExisting = if (resolvedPersonId != null && summary.netDirection == entryForSheet.direction && summary.netAmountPaise > 0L) {
                    { txId ->
                        val result = effectiveLinkExistingResult(txId, resolvedPersonId)
                        if (result.isSuccess) {
                            haptics.confirm()
                            settlingOwedId = null
                            settlingOwedBaseline = null
                        }
                        result
                    }
                } else null
            )
        }
    }
    if (settlingNet) {
        val netDir = summary.netDirection
        val netAmt = summary.netAmountPaise
        val netRemoved = netDir == null || netAmt <= 0L
        val effectiveDir = netDir ?: OwedDirection.OWED_TO_ME
        SettleBalanceBottomSheet(
            title = "Settle Up with ${summary.displayName}",
            subtitle = if (effectiveDir == OwedDirection.OWED_TO_ME) {
                "Receive settlement from ${summary.displayName}"
            } else {
                "Pay settlement to ${summary.displayName}"
            },
            maxAmountPaise = netAmt,
            isIncoming = effectiveDir == OwedDirection.OWED_TO_ME,
            targetRemoved = netRemoved,
            accounts = accounts,
            target = SettlementTarget.Person(summary.normalizedName),
            amountsHidden = amountsHidden,
            personSummary = summary,
            transactions = transactions,
            linkedTransactionIds = linkedTransactionIds,
            onDismiss = { settlingNet = false },
            onConfirm = { command ->
                val result = effectiveConfirmSettlementResult(command)
                if (result.isSuccess) {
                    haptics.confirm()
                    settlingNet = false
                }
                result
            },
            onLinkExisting = personId?.let { targetPersonId ->
                { txId ->
                    val result = effectiveLinkExistingResult(txId, targetPersonId)
                    if (result.isSuccess) {
                        haptics.confirm()
                        settlingNet = false
                    }
                    result
                }
            }
        )
    }
    if (confirmingSquareOff) {
        SquareOffConfirmDialog(
            displayName = summary.displayName,
            amountPaise = summary.pendingOwedToMePaise,
            canSquareOff = summary.canSquareOff,
            amountsHidden = amountsHidden,
            onDismiss = { confirmingSquareOff = false },
            onConfirm = {
                val result = effectiveSquareOffResult(summary.normalizedName)
                if (result.isSuccess) {
                    haptics.confirm()
                    confirmingSquareOff = false
                }
                result
            }
        )
    }
    if (confirmingQuickClose) {
        val closeDirection = summary.netDirection ?: OwedDirection.OWED_TO_ME
        QuickCloseConfirmDialog(
            target = SettlementTarget.Person(summary.normalizedName),
            displayName = summary.displayName,
            amountPaise = summary.netAmountPaise,
            isIncoming = closeDirection == OwedDirection.OWED_TO_ME,
            canQuickClose = summary.netDirection != null && summary.netAmountPaise in 1L..SettlementLedgerManager.QUICK_CLOSE_MAX_PAISE,
            amountsHidden = amountsHidden,
            onDismiss = { confirmingQuickClose = false },
            onConfirm = { command ->
                val result = effectiveConfirmSettlementResult(command)
                if (result.isSuccess) {
                    haptics.confirm()
                    confirmingQuickClose = false
                }
                result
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
    amountsHidden: Boolean,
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
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (isRoundOff) {
                    Surface(
                        shape = CircleShape,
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
                        text = formatMaskedTransactionTitle(
                            transaction = tx,
                            amountsHidden = amountsHidden,
                            fallback = "Settlement round-off",
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = contentColor,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    val kindLabel = if (tx.type == TransactionType.EXPENSE) "Expense" else "Income"
                    Text(
                        text = "${formatDdMmmYyyy(dateEpochDay)} · $kindLabel ${formatLedgerAmount(appliedPaise, amountsHidden)} · Non-cash",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = contentColor.copy(alpha = 0.85f)
                    )
                } else {
                    val allocLabel = tx?.let {
                        formatMaskedTransactionTitle(
                            transaction = it,
                            amountsHidden = amountsHidden,
                            fallback = "Linked transaction",
                        )
                    } ?: "Linked settlement"
                    Text(
                        text = "Linked: $allocLabel",
                        style = MaterialTheme.typography.labelMedium,
                        color = contentColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${formatDdMmmYyyy(dateEpochDay)} · Applied ${formatLedgerAmount(appliedPaise, amountsHidden)}",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = contentColor.copy(alpha = 0.85f)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onViewTransaction != null) {
                    TextButton(
                        onClick = onViewTransaction,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) { Text("View") }
                }
                if (onUnlink != null) {
                    TextButton(
                        onClick = onUnlink,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) { Text("Unlink") }
                }
            }
        }
    }
}

@Composable
private fun QuickCloseConfirmDialog(
    target: SettlementTarget.Person,
    displayName: String,
    amountPaise: Long,
    isIncoming: Boolean,
    canQuickClose: Boolean = true,
    amountsHidden: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: suspend (SettlementCommand) -> Result<Unit>,
) {
    val coroutineScope = rememberCoroutineScope()
    val entryTypeLabel = if (isIncoming) "Expense" else "Income"
    val previewNote = formatMaskedZeroCashWriteOffNote(amountPaise, displayName, amountsHidden)
    val direction = if (isIncoming) OwedDirection.OWED_TO_ME else OwedDirection.I_OWE
    val retryCache = remember(target) { SettlementRetryTokenCache() }
    var acknowledgedState by remember(target) { mutableStateOf(Triple(displayName, amountPaise, isIncoming)) }
    val currentState = Triple(displayName, amountPaise, isIncoming)
    val meaningChanged = acknowledgedState != currentState || !canQuickClose
    var confirmSubmitted by remember(target) { mutableStateOf(false) }
    var submitError by remember(target) { mutableStateOf<String?>(null) }
    val displayAmt = formatLedgerAmount(amountPaise, amountsHidden)
    ExpressiveConfirmationDialog(
        title = "Round off & close balance?",
        confirmLabel = "Round off & Close",
        onDismiss = { if (!confirmSubmitted) onDismiss() },
        onConfirm = {
            if (confirmSubmitted || meaningChanged) return@ExpressiveConfirmationDialog
            confirmSubmitted = true
            submitError = null
            val fingerprint = SettlementSubmissionFingerprint(
                target = target,
                direction = direction,
                amountPaise = 0L,
                accountId = 0L,
                accountBalancePaise = 0L,
                pendingAmountPaise = amountPaise,
                roundOff = true,
            )
            val cmd = retryCache.commandFor(fingerprint)
            coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                val res = try {
                    onConfirm(cmd)
                } catch (c: CancellationException) {
                    if (currentCoroutineContext().isActive) {
                        Result.failure(IllegalStateException("Confirmation was interrupted. Review and retry.", c))
                    } else {
                        throw c
                    }
                }
                confirmSubmitted = false
                if (res.isSuccess) {
                    retryCache.clear()
                } else {
                    submitError = res.exceptionOrNull()?.message ?: "Unable to close balance. Review and retry."
                }
            }
        },
        confirmEnabled = !confirmSubmitted && !meaningChanged,
        isSubmitting = confirmSubmitted,
        message = if (isIncoming) {
            "$displayName owes you $displayAmt. Closing with ₹0 received will log:"
        } else {
            "You owe $displayName $displayAmt. Closing with ₹0 paid will log:"
        },
        bodyContent = {
            if (meaningChanged) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (!canQuickClose) {
                                "This balance can no longer be closed with ₹0 write-off."
                            } else {
                                "The pending balance or direction changed while this dialog was open."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        if (canQuickClose) {
                            OutlinedButton(
                                onClick = {
                                    acknowledgedState = currentState
                                    submitError = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Review Updated Details")
                            }
                        }
                    }
                }
            }
            submitError?.let { msg ->
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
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
                        text = "$entryTypeLabel $displayAmt · ${SettlementLedgerManager.SETTLEMENT_ROUNDOFF_CATEGORY_NAME}",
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
        },
    )
}

@Composable
private fun SquareOffConfirmDialog(
    displayName: String,
    amountPaise: Long,
    canSquareOff: Boolean = true,
    amountsHidden: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: suspend () -> Result<Unit>
) {
    val coroutineScope = rememberCoroutineScope()
    var acknowledgedState by remember { mutableStateOf(displayName to amountPaise) }
    val currentState = displayName to amountPaise
    val meaningChanged = acknowledgedState != currentState || !canSquareOff
    var confirmSubmitted by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<String?>(null) }
    val displayAmt = formatLedgerAmount(amountPaise, amountsHidden)
    ExpressiveConfirmationDialog(
        title = "Square off with $displayName?",
        confirmLabel = "Square Off",
        onDismiss = { if (!confirmSubmitted) onDismiss() },
        onConfirm = {
            if (confirmSubmitted || meaningChanged) return@ExpressiveConfirmationDialog
            confirmSubmitted = true
            submitError = null
            coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                val res = try {
                    onConfirm()
                } catch (c: CancellationException) {
                    if (currentCoroutineContext().isActive) {
                        Result.failure(IllegalStateException("Confirmation was interrupted. Review and retry.", c))
                    } else {
                        throw c
                    }
                }
                confirmSubmitted = false
                if (res.isFailure) {
                    submitError = res.exceptionOrNull()?.message ?: "Unable to square off balances. Review and retry."
                }
            }
        },
        confirmEnabled = !confirmSubmitted && !meaningChanged,
        isSubmitting = confirmSubmitted,
        message = "You owe $displayAmt and $displayName owes you $displayAmt. " +
            "Squaring off will mark all pending entries for $displayName as settled with no bank transaction or balance change.",
        bodyContent = if (meaningChanged || submitError != null) {
            {
                if (meaningChanged) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = if (!canSquareOff) {
                                    "Opposing balances changed and are no longer eligible for equal square-off."
                                } else {
                                    "Pending balances changed while this confirmation was open."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            if (canSquareOff) {
                                OutlinedButton(
                                    onClick = {
                                        acknowledgedState = currentState
                                        submitError = null
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Review Updated Details")
                                }
                            }
                        }
                    }
                }
                submitError?.let { msg ->
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        } else null,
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
    onDelete: (Long) -> Unit,
    amountsHiddenOverride: Boolean? = null,
) {
    val context = LocalContext.current
    val observedHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val amountsHidden = amountsHiddenOverride ?: observedHidden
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
                                "${if (balance > 0) "Owed to you" else "You owe"}: ${formatLedgerAmount(abs(balance), amountsHidden)}",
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
        var actionSubmitted by remember(dialogPerson.id, isRename) { mutableStateOf(false) }
        if (!isRename) {
            ExpressiveConfirmationDialog(
                title = "Delete person?",
                confirmLabel = "Delete",
                message = "This person has no historical shared expenses or Ledger records and will be removed.",
                isDestructive = true,
                isSubmitting = actionSubmitted,
                onDismiss = { editing = null; deleting = null },
                onConfirm = {
                    if (!actionSubmitted) {
                        actionSubmitted = true
                        onDelete(dialogPerson.id)
                        editing = null
                        deleting = null
                    }
                },
            )
        } else {
            AlertDialog(
                onDismissRequest = { if (!actionSubmitted) { editing = null; deleting = null } },
                shape = ExpressiveDialogShape,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                title = { Text("Rename person", style = MaterialTheme.typography.titleLarge) },
                text = {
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
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (!actionSubmitted && renameName.isNotBlank()) {
                                actionSubmitted = true
                                haptics.confirm()
                                onRename(dialogPerson.id, renameName.trim())
                                editing = null
                                deleting = null
                            }
                        },
                        enabled = !actionSubmitted &&
                            renameName.isNotBlank() &&
                            PersonalLedgerCalculator.normalizePersonKey(renameName).let { it != "you" && it != "me" } &&
                            people.none {
                                it.id != dialogPerson.id &&
                                    PersonalLedgerCalculator.normalizePersonKey(it.name) == PersonalLedgerCalculator.normalizePersonKey(renameName)
                            },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) { Text("Save") }
                },
                dismissButton = {
                    TextButton(
                        onClick = { haptics.click(); editing = null; deleting = null },
                        enabled = !actionSubmitted,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) { Text("Cancel") }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoanHistoryDialog(
    loan: LoanEntity,
    repayments: List<LoanRepaymentRecord>,
    accounts: List<AccountEntity>,
    amountsHidden: Boolean,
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
                                "Paid: ${formatLedgerAmount(loan.principalPaidPaise, amountsHidden)}",
                                style = MaterialTheme.typography.labelLarge.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                if (amountsHidden) "••% Paid" else "${(repaidRatio * 100).toInt()}% Paid",
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            "Remaining: ${formatLedgerAmount(loan.currentOutstandingPaise, amountsHidden)}",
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
                                    formatLedgerAmount(tx.amountPaise, amountsHidden),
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoanRepaySheet(
    loan: LoanEntity,
    accounts: List<AccountEntity>,
    amountsHidden: Boolean,
    onDismiss: () -> Unit,
    onRepay: suspend (Long, Long) -> Result<Unit>,
) {
    val haptics = rememberSpendTrackHaptics()
    val coroutineScope = rememberCoroutineScope()
    var repayment by rememberSaveable(loan.id) { mutableStateOf("") }
    val paymentAccounts = remember(accounts) { accounts.filterNot { it.isCreditCard || it.isSliceAtom } }
    var selectedAccountId by rememberSaveable(loan.id) { mutableStateOf(paymentAccounts.firstOrNull()?.id) }
    var hadInitialAccount by rememberSaveable(loan.id) { mutableStateOf(paymentAccounts.isNotEmpty()) }
    var accountMenuExpanded by remember { mutableStateOf(false) }
    val accountBinding = resolveBoundAccount(paymentAccounts, selectedAccountId)
    val selectedAccount = accountBinding.selectedAccount
    val parsedRepaymentPaise = parsePaise(repayment)
    val repaymentPaise = (parsedRepaymentPaise ?: 0L).coerceAtMost(loan.currentOutstandingPaise)
    val emiTargetPaise = loan.emiPaise.coerceAtMost(loan.currentOutstandingPaise)
    val showUseEmi = loan.emiPaise > 0L &&
        loan.currentOutstandingPaise > 0L &&
        parsedRepaymentPaise != emiTargetPaise
    val invalidAmount = repayment.isNotBlank() && (parsedRepaymentPaise == null || parsedRepaymentPaise <= 0L)

    var repaySubmitted by remember(loan.id) { mutableStateOf(false) }
    var repayError by remember(loan.id) { mutableStateOf<String?>(null) }
    var acknowledgedLoanState by remember(loan.id) {
        mutableStateOf(Triple(loan.currentOutstandingPaise, selectedAccount?.id, selectedAccount?.balancePaise))
    }
    val currentLoanState = Triple(loan.currentOutstandingPaise, selectedAccount?.id, selectedAccount?.balancePaise)
    val loanChanges = buildList {
        if (accountBinding.wasSelectedAccountRemoved) add("Selected payment account is no longer available.")
        if (acknowledgedLoanState.first != loan.currentOutstandingPaise) add("Loan outstanding balance changed.")
        if (!accountBinding.wasSelectedAccountRemoved &&
            acknowledgedLoanState.second != null &&
            acknowledgedLoanState.second == selectedAccount?.id &&
            acknowledgedLoanState.third != selectedAccount?.balancePaise
        ) {
            add("Selected account balance changed.")
        }
    }
    val requiresReReview = loanChanges.isNotEmpty()
    LaunchedEffect(paymentAccounts.isNotEmpty()) {
        if (selectedAccountId == null && !hadInitialAccount && paymentAccounts.isNotEmpty()) {
            val first = paymentAccounts.first()
            selectedAccountId = first.id
            hadInitialAccount = true
            acknowledgedLoanState = acknowledgedLoanState.copy(second = first.id, third = first.balancePaise)
        }
    }

    LedgerExpressiveModalSheet(
        title = "Record Repayment",
        subtitle = loan.name,
        onDismiss = onDismiss,
        closeContentDescription = "Close repayment sheet",
        dismissEnabled = !repaySubmitted,
        modifier = Modifier.testTag("LoanRepaySheet"),
    ) {
        SpendTrackTonalTextField(
            value = repayment,
            onValueChange = { repayment = it },
            label = "Principal repayment",
            prefixText = "₹",
            placeholder = if (loan.emiPaise > 0L) {
                if (amountsHidden) "EMI: ₹••••" else "EMI: ${formatPaiseInput(loan.emiPaise)}"
            } else null,
            supportingText = if (invalidAmount) "Enter an amount greater than ₹0.00." else null,
            isError = invalidAmount,
            shape = LedgerInputShape,
            trailingContent = if (showUseEmi) {
                {
                    FilledTonalButton(
                        onClick = {
                            haptics.selection()
                            repayment = formatPaiseInput(emiTargetPaise)
                        },
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .defaultMinSize(minHeight = 40.dp),
                    ) {
                        Text("Use EMI", maxLines = 1, softWrap = false)
                    }
                }
            } else null,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Done,
            ),
            singleLine = true,
        )

        if (paymentAccounts.isNotEmpty()) {
            Box(Modifier.fillMaxWidth()) {
                SpendTrackTonalSelectionField(
                    label = "Pay from",
                    value = selectedAccount?.name ?: "Select account",
                    supportingText = selectedAccount?.let { acc ->
                        if (amountsHidden) "Balance hidden" else "Balance: ${money(acc.balancePaise)}"
                    },
                    onClick = { accountMenuExpanded = true },
                    shape = LedgerInputShape,
                )
                DropdownMenu(
                    expanded = accountMenuExpanded,
                    onDismissRequest = { accountMenuExpanded = false },
                ) {
                    paymentAccounts.forEachIndexed { index, acc ->
                        val balanceText = if (amountsHidden) "₹••••" else money(acc.balancePaise)
                        DropdownMenuItem(
                            text = { Text("${acc.name} ($balanceText)") },
                            onClick = {
                                haptics.selection()
                                selectedAccountId = acc.id
                                repayError = null
                                acknowledgedLoanState = acknowledgedLoanState.copy(second = acc.id, third = acc.balancePaise)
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

        Surface(
            shape = LedgerInputShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = spendTrackTonalBorder(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Outstanding: ${formatLedgerAmount(loan.currentOutstandingPaise, amountsHidden)}",
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Paid: ${formatLedgerAmount(loan.principalPaidPaise, amountsHidden)}",
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (requiresReReview) {
            Surface(
                shape = LedgerInputShape,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth().testTag("LoanRepayReReviewBanner"),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = loanChanges.joinToString(" "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    if (!accountBinding.wasSelectedAccountRemoved) {
                        OutlinedButton(
                            onClick = {
                                acknowledgedLoanState = currentLoanState
                                repayError = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Review Updated Details")
                        }
                    }
                }
            }
        }
        repayError?.let { msg ->
            Surface(
                shape = LedgerInputShape,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        Button(
            onClick = {
                selectedAccount?.let { acc ->
                    if (!repaySubmitted && !requiresReReview && repaymentPaise > 0L) {
                        repaySubmitted = true
                        repayError = null
                        coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            val res = try {
                                onRepay(acc.id, repaymentPaise)
                            } catch (c: CancellationException) {
                                if (currentCoroutineContext().isActive) {
                                    Result.failure(IllegalStateException("Repayment submission was interrupted. Review and retry.", c))
                                } else {
                                    throw c
                                }
                            }
                            repaySubmitted = false
                            if (res.isFailure) {
                                repayError = res.exceptionOrNull()?.message ?: "Unable to record repayment. Review and retry."
                            }
                        }
                    }
                }
            },
            enabled = !repaySubmitted && !requiresReReview && parsedRepaymentPaise != null && parsedRepaymentPaise > 0L && selectedAccount != null && loan.currentOutstandingPaise > 0L,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp),
        ) {
            Text(
                text = if (parsedRepaymentPaise != null && parsedRepaymentPaise > 0L) {
                    "Pay ${money(repaymentPaise)}"
                } else {
                    "Pay"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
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
        var deleteSubmitted by remember(loan.id) { mutableStateOf(false) }
        ExpressiveConfirmationDialog(
            title = "Delete loan?",
            confirmLabel = "Delete",
            message = "Remove \"${loan.name}\" from Loans? Previously recorded repayment transactions will remain in Transactions.",
            isDestructive = true,
            isSubmitting = deleteSubmitted,
            onDismiss = { confirmDelete = false },
            onConfirm = {
                if (!deleteSubmitted) {
                    deleteSubmitted = true
                    confirmDelete = false
                    onDelete()
                }
            },
        )
    }

    LedgerFormScaffold(
        title = "Edit Loan",
        subtitle = loan.name,
        saveButtonText = "Save Changes",
        saveEnabled = canSaveDetails,
        onBack = onBack,
        onSave = {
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
        trailingHeaderContent = {
            val deleteInteraction = remember { MutableInteractionSource() }
            FilledTonalIconButton(
                onClick = { haptics.click(); confirmDelete = true },
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
                interactionSource = deleteInteraction,
                modifier = Modifier
                    .size(48.dp)
                    .pressScale(deleteInteraction, targetScale = SpendTrackMotion.ScaleIcon),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = "Delete loan",
                )
            }
        },
    ) {
        ExpressiveSettingsSectionHeader("Details")
        SpendTrackTonalTextField(
            value = name,
            onValueChange = { name = it },
            label = "Loan name",
            shape = LedgerInputShape,
            singleLine = true,
        )
        SpendTrackTonalDateField(
            label = "Next due date",
            dateText = formatDdMmmYyyy(dueEpochDay),
            onClick = { showDatePicker = true },
            shape = LedgerInputShape,
        )

        ExpressiveSettingsSectionHeader("Balance")
        SpendTrackTonalTextField(
            value = principalText,
            onValueChange = { next ->
                principalText = next
                val nextPrincipal = parsePaise(next)
                val currentPaid = parsePaise(paidText)
                if (nextPrincipal != null && currentPaid != null && nextPrincipal >= 0L && currentPaid >= 0L && nextPrincipal >= currentPaid) {
                    outstandingText = formatPaiseInput(nextPrincipal - currentPaid)
                }
            },
            label = "Total principal",
            prefixText = "₹",
            shape = LedgerInputShape,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
        )
        LedgerResponsiveFieldPair(
            first = { fieldMod ->
                SpendTrackTonalTextField(
                    value = paidText,
                    onValueChange = { next ->
                        paidText = next
                        val nextPaid = parsePaise(next)
                        val currentPrincipal = parsePaise(principalText)
                        if (currentPrincipal != null && nextPaid != null && currentPrincipal >= 0L && nextPaid >= 0L) {
                            outstandingText = formatPaiseInput((currentPrincipal - nextPaid).coerceAtLeast(0L))
                        }
                    },
                    modifier = fieldMod,
                    label = "Paid so far",
                    prefixText = "₹",
                    shape = LedgerInputShape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            },
            second = { fieldMod ->
                SpendTrackTonalTextField(
                    value = outstandingText,
                    onValueChange = { next ->
                        outstandingText = next
                        val nextOut = parsePaise(next)
                        val currentPrincipal = parsePaise(principalText)
                        if (currentPrincipal != null && nextOut != null && currentPrincipal >= 0L && nextOut >= 0L) {
                            paidText = formatPaiseInput((currentPrincipal - nextOut).coerceAtLeast(0L))
                        }
                    },
                    modifier = fieldMod,
                    label = "Outstanding",
                    prefixText = "₹",
                    shape = LedgerInputShape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            },
        )

        ExpressiveSettingsSectionHeader("Terms")
        LedgerResponsiveFieldPair(
            first = { fieldMod ->
                SpendTrackTonalTextField(
                    value = emiText,
                    onValueChange = { emiText = it },
                    modifier = fieldMod,
                    label = "EMI",
                    prefixText = "₹",
                    shape = LedgerInputShape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            },
            second = { fieldMod ->
                SpendTrackTonalTextField(
                    value = tenureText,
                    onValueChange = { tenureText = it.filter(Char::isDigit) },
                    modifier = fieldMod,
                    label = "Tenure (mo)",
                    shape = LedgerInputShape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
            },
        )
        LedgerResponsiveFieldPair(
            first = { fieldMod ->
                SpendTrackTonalTextField(
                    value = interestRateText,
                    onValueChange = { interestRateText = it },
                    modifier = fieldMod,
                    label = "Interest (%)",
                    shape = LedgerInputShape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            },
            second = { fieldMod ->
                SpendTrackTonalTextField(
                    value = interestPaidText,
                    onValueChange = { interestPaidText = it },
                    modifier = fieldMod,
                    label = "Interest paid",
                    prefixText = "₹",
                    shape = LedgerInputShape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            },
        )

        ExpressiveSettingsSectionHeader("Settings")
        SpendTrackTonalSwitchCard(
            title = "Include in net worth",
            checked = includeInNetWorth,
            onCheckedChange = { includeInNetWorth = it },
            shape = LedgerInputShape,
        )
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
        Spacer(Modifier.padding(bottom = 8.dp))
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
    amountsHidden: Boolean,
    onDismiss: () -> Unit,
    onSave: (OwedEntity) -> Unit,
    onDelete: () -> Unit,
    onOpenSettle: (() -> Unit)? = null
) {
    val haptics = rememberSpendTrackHaptics()
    var person by remember(owed.id) { mutableStateOf(owed.personName) }
    var note by remember(owed.id) { mutableStateOf(owed.note) }
    val isIncoming = owed.direction == OwedDirection.OWED_TO_ME
    var actionSubmitted by remember(owed.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!actionSubmitted) onDismiss() },
        shape = ExpressiveDialogShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Manage Owed Entry", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shape = LedgerCardShape,
                    border = spendTrackTonalBorder(),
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
                            text = formatLedgerAmount(owed.amountPaise, amountsHidden),
                            style = MaterialTheme.typography.titleLarge.tabular(),
                            fontWeight = FontWeight.Bold
                        )
                        if (owed.repaidAmountPaise > 0) {
                            Text(
                                text = "Already repaid: ${formatLedgerAmount(owed.repaidAmountPaise, amountsHidden)}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                SpendTrackTonalTextField(
                    value = person,
                    onValueChange = { person = it },
                    label = "Person",
                    shape = LedgerInputShape,
                    singleLine = true,
                )
                SpendTrackTonalTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = "Note",
                    shape = LedgerInputShape,
                    singleLine = true,
                )

                if (owed.amountPaise > 0 && onOpenSettle != null) {
                    Button(
                        onClick = {
                            haptics.click()
                            onOpenSettle()
                        },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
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
                TextButton(
                    onClick = { if (!actionSubmitted) { haptics.click(); onDismiss() } },
                    enabled = !actionSubmitted,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        if (!actionSubmitted) {
                            actionSubmitted = true
                            haptics.confirm()
                            onSave(owed.copy(personName = person.trim(), note = note.trim()))
                        }
                    },
                    enabled = !actionSubmitted && person.isNotBlank(),
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Save")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (!actionSubmitted) {
                        actionSubmitted = true
                        haptics.reject()
                        onDelete()
                    }
                },
                enabled = !actionSubmitted,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("Delete")
            }
        }
    )
}



@Composable
private fun SettleOwedDialog(
    owed: OwedEntity,
    targetRemoved: Boolean = false,
    accounts: List<AccountEntity> = emptyList(),
    amountsHidden: Boolean = false,
    personSummary: PersonLedgerSummary? = null,
    transactions: List<TransactionEntity> = emptyList(),
    linkedTransactionIds: Set<Long> = emptySet(),
    onDismiss: () -> Unit,
    onConfirm: suspend (SettlementCommand) -> Result<Unit>,
    onLinkExisting: (suspend (Long) -> Result<Unit>)? = null,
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
        targetRemoved = targetRemoved,
        accounts = accounts,
        target = SettlementTarget.Owed(owed.id),
        amountsHidden = amountsHidden,
        personSummary = personSummary,
        transactions = transactions,
        linkedTransactionIds = linkedTransactionIds,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
        onLinkExisting = onLinkExisting,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettleBalanceBottomSheet(
    title: String,
    subtitle: String,
    maxAmountPaise: Long,
    isIncoming: Boolean,
    targetRemoved: Boolean = false,
    accounts: List<AccountEntity>,
    target: SettlementTarget,
    amountsHidden: Boolean,
    personSummary: PersonLedgerSummary? = null,
    transactions: List<TransactionEntity> = emptyList(),
    linkedTransactionIds: Set<Long> = emptySet(),
    onDismiss: () -> Unit,
    onConfirm: suspend (SettlementCommand) -> Result<Unit>,
    onLinkExisting: (suspend (Long) -> Result<Unit>)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()
    val coroutineScope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val canLinkExisting = onLinkExisting != null && personSummary != null && personSummary.netDirection != null
    val targetKey = remember(target) {
        when (target) {
            is SettlementTarget.Owed -> "owed_${target.id}"
            is SettlementTarget.Person -> "person_${target.normalizedName}"
        }
    }
    var activeTab by rememberSaveable(targetKey) { mutableStateOf(SettlementSheetTab.RECORD_NEW) }

    val eligibleAccounts = remember(accounts, isIncoming) {
        if (isIncoming) accounts.filterNot { it.isSliceAtom }
        else accounts.filterNot { it.isCreditCard || it.isSliceAtom }
    }
    var selectedAccountId by rememberSaveable(targetKey) { mutableStateOf(eligibleAccounts.firstOrNull()?.id) }
    var hadInitialAccountSelection by rememberSaveable(targetKey) { mutableStateOf(eligibleAccounts.isNotEmpty()) }
    var accountMenuExpanded by remember { mutableStateOf(false) }
    val accountBinding = resolveBoundAccount(eligibleAccounts, selectedAccountId)
    val selectedAccount = accountBinding.selectedAccount

    val retryCache = rememberSaveable(targetKey, saver = SettlementRetryTokenCache.Saver) {
        SettlementRetryTokenCache()
    }
    var retryStateRevision by remember(targetKey) { mutableIntStateOf(0) }
    val pendingUncertain = retryStateRevision >= 0 && retryCache.hasUncertainAttempt
    var amountManuallyEdited by rememberSaveable(targetKey) { mutableStateOf(false) }
    var amountText by rememberSaveable(targetKey) {
        mutableStateOf(if (amountsHidden) "" else formatPaiseInput(maxAmountPaise))
    }
    LaunchedEffect(amountsHidden) {
        if (amountsHidden && !amountManuallyEdited && amountText.isNotBlank()) {
            amountText = ""
        }
    }
    var roundOffEnabled by rememberSaveable(targetKey) { mutableStateOf(false) }
    var isSubmitting by remember(targetKey) { mutableStateOf(false) }
    var submissionError by remember(targetKey) { mutableStateOf<String?>(null) }
    val parsedEnteredPaise = parsePaise(amountText)
    val enteredPaise = parsedEnteredPaise ?: 0L
    val invalidAmount = amountText.isNotBlank() && (parsedEnteredPaise == null || parsedEnteredPaise <= 0L)
    val roundOffUi = SettlementRoundOffPolicy.computeSettleUpUiState(
        pendingPaise = maxAmountPaise,
        enteredPaise = enteredPaise,
        userToggleEnabled = roundOffEnabled,
        isIncoming = isIncoming,
    )
    val diffPaise = roundOffUi.diffPaise
    val differsFromPending = roundOffUi.differsFromPending
    val effectiveRoundOff = roundOffUi.effectiveToggleEnabled
    val isToggleLocked = roundOffUi.isToggleLocked
    val isSmallDiffSuggestion = roundOffUi.isSmallDiffSuggested
    val isLargeGapWarning = roundOffUi.showLargeGapWarning
    val isRoundOffExpense = roundOffUi.isRoundOffExpense

    var searchQuery by rememberSaveable(targetKey) { mutableStateOf("") }
    var selectedTxId by rememberSaveable(targetKey) { mutableStateOf<Long?>(null) }
    val accountMap = remember(accounts) { accounts.associateBy { it.id } }
    val allEligibleTransactions = remember(personSummary, transactions, linkedTransactionIds) {
        SettlementTransactionMatcher.findEligibleTransactions(
            personSummary = personSummary,
            transactions = transactions,
            linkedTransactionIds = linkedTransactionIds,
        )
    }
    val filteredEligibleTransactions = remember(allEligibleTransactions, searchQuery, accountMap, amountsHidden) {
        val q = searchQuery.trim()
        if (q.isBlank()) allEligibleTransactions
        else allEligibleTransactions.filter { candidate ->
            val tx = candidate.transaction
            val accName = accountMap[tx.accountId]?.name.orEmpty()
            val formattedAmt = if (amountsHidden) "" else money(tx.amountPaise)
            val formattedDate = formatDdMmmYyyy(tx.dateEpochDay)
            tx.description.contains(q, ignoreCase = true) ||
                accName.contains(q, ignoreCase = true) ||
                (formattedAmt.isNotEmpty() && formattedAmt.contains(q, ignoreCase = true)) ||
                formattedDate.contains(q, ignoreCase = true)
        }
    }
    val selectedCandidate = remember(allEligibleTransactions, selectedTxId) {
        selectedTxId?.let { id -> allEligibleTransactions.firstOrNull { it.transaction.id == id } }
    }
    val personOwedBalance = personSummary?.netAmountPaise ?: maxAmountPaise

    val currentContext = SettlementMaterialContext(
        tab = activeTab,
        isIncoming = isIncoming,
        pendingAmountPaise = maxAmountPaise,
        accountId = selectedAccount?.id,
        accountBalancePaise = selectedAccount?.balancePaise,
        accountRemoved = accountBinding.wasSelectedAccountRemoved,
        selectedTxId = selectedCandidate?.transaction?.id,
        selectedTxAmountPaise = selectedCandidate?.transaction?.amountPaise,
        selectedTxAccountId = selectedCandidate?.transaction?.accountId,
        selectedTxAccountBalancePaise = selectedCandidate?.transaction?.accountId?.let { id -> accountMap[id]?.balancePaise },
        targetRemoved = targetRemoved,
    )
    var acknowledgedContext by remember(targetKey) { mutableStateOf(currentContext) }
    val meaningChanges = remember(acknowledgedContext, currentContext, amountsHidden) {
        detectSettlementMeaningChanges(acknowledgedContext, currentContext, amountsHidden)
    }
    val requiresReReview = meaningChanges.isNotEmpty()
    LaunchedEffect(eligibleAccounts) {
        if (selectedAccountId == null && !hadInitialAccountSelection && eligibleAccounts.isNotEmpty()) {
            val first = eligibleAccounts.first()
            selectedAccountId = first.id
            hadInitialAccountSelection = true
            acknowledgedContext = acknowledgedContext.copy(
                accountId = first.id,
                accountBalancePaise = first.balancePaise,
                accountRemoved = false,
            )
        }
    }
    val currentFingerprint = selectedAccount?.let { acc ->
        SettlementSubmissionFingerprint(
            target = target,
            direction = if (isIncoming) OwedDirection.OWED_TO_ME else OwedDirection.I_OWE,
            amountPaise = enteredPaise,
            accountId = acc.id,
            accountBalancePaise = acc.balancePaise,
            pendingAmountPaise = maxAmountPaise,
            roundOff = differsFromPending && effectiveRoundOff,
        )
    }
    val blocksChangedPendingPayload = pendingUncertain && currentFingerprint != null && !retryCache.matchesPendingIntent(currentFingerprint)
    val canConfirmRecordNew = !requiresReReview &&
        !blocksChangedPendingPayload &&
        !targetRemoved &&
        parsedEnteredPaise != null &&
        parsedEnteredPaise > 0L &&
        selectedAccount != null

    LedgerExpressiveModalSheet(
        title = title,
        subtitle = subtitle,
        onDismiss = onDismiss,
        closeContentDescription = "Close settle up sheet",
        dismissEnabled = !isSubmitting,
        modifier = Modifier.testTag("SettleBalanceBottomSheet"),
    ) {
        if (requiresReReview) {
            Surface(
                shape = LedgerInputShape,
                color = colors.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("SettlementReReviewBanner"),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = meaningChanges.joinToString(" "),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onErrorContainer,
                    )
                    if (!targetRemoved && !accountBinding.wasSelectedAccountRemoved) {
                        OutlinedButton(
                            onClick = {
                                if (acknowledgedContext.selectedTxId != null && currentContext.selectedTxId == null) {
                                    selectedTxId = null
                                }
                                acknowledgedContext = currentContext
                                submissionError = null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("SettlementReviewUpdatedButton"),
                        ) {
                            Text("Review Updated Details")
                        }
                    }
                }
            }
        }
        if (pendingUncertain) {
            Surface(
                shape = LedgerInputShape,
                color = colors.tertiaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("SettlementPendingAttemptBanner"),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (blocksChangedPendingPayload) {
                            "A previous confirmation has an unconfirmed result. Restore its original details to retry safely, or discard that pending attempt before submitting different details."
                        } else {
                            "Previous confirmation has an unconfirmed result. Retrying will reuse the same confirmation ID so a second receipt cannot be posted."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onTertiaryContainer,
                    )
                    OutlinedButton(
                        onClick = {
                            retryCache.clear()
                            retryStateRevision += 1
                            submissionError = null
                        },
                        enabled = !isSubmitting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("SettlementDiscardPendingButton"),
                    ) {
                        Text("Discard Unconfirmed Attempt")
                    }
                }
            }
        }
        submissionError?.let { errorMsg ->
            Surface(
                shape = LedgerInputShape,
                color = colors.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("SettlementErrorBanner"),
            ) {
                Text(
                    text = errorMsg,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        if (canLinkExisting) {
            SpendTrackTonalConnectedSelector(
                options = listOf(SettlementSheetTab.RECORD_NEW, SettlementSheetTab.LINK_EXISTING),
                selected = activeTab,
                onSelect = { tab ->
                    activeTab = tab
                    acknowledgedContext = acknowledgedContext.copy(tab = tab)
                },
                label = { tab ->
                    when (tab) {
                        SettlementSheetTab.RECORD_NEW -> "Create New Entry"
                        SettlementSheetTab.LINK_EXISTING -> "Link Existing Transaction"
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (activeTab == SettlementSheetTab.RECORD_NEW || !canLinkExisting) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SpendTrackTonalTextField(
                    value = amountText,
                    onValueChange = {
                        amountManuallyEdited = true
                        amountText = it
                    },
                    label = if (isIncoming) "Amount received" else "Amount paid",
                    prefixText = "₹",
                    supportingText = if (invalidAmount) {
                        "Enter a valid amount greater than ₹0.00."
                    } else {
                        "Exact pending balance: ${formatLedgerAmount(maxAmountPaise, amountsHidden)}"
                    },
                    isError = invalidAmount,
                    shape = LedgerInputShape,
                    trailingContent = if (enteredPaise != maxAmountPaise) {
                        {
                            FilledTonalButton(
                                    onClick = {
                                        haptics.selection()
                                        amountManuallyEdited = true
                                        amountText = formatPaiseInput(maxAmountPaise)
                                        roundOffEnabled = false
                                    },
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .defaultMinSize(minHeight = 40.dp),
                            ) {
                                Text("Exact", maxLines = 1, softWrap = false)
                            }
                        }
                    } else null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    singleLine = true,
                )

                AnimatedVisibility(
                    visible = differsFromPending,
                    enter = SpendTrackMotion.expandEnter(reducedMotion),
                    exit = SpendTrackMotion.expandExit(reducedMotion),
                ) {
                    val toggleCardBg = when {
                        isSmallDiffSuggestion -> colors.primaryContainer.copy(alpha = 0.42f)
                        else -> colors.surfaceContainerLow
                    }
                    val toggleBorder = if (isSmallDiffSuggestion) {
                        BorderStroke(1.dp, colors.primary.copy(alpha = 0.55f))
                    } else {
                        spendTrackTonalBorder()
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                        shape = LedgerInputShape,
                        colors = CardDefaults.cardColors(containerColor = toggleCardBg),
                        border = toggleBorder,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable(enabled = !isToggleLocked) {
                                        haptics.selection()
                                        roundOffEnabled = !roundOffEnabled
                                    },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (isToggleLocked) {
                                        Surface(
                                            shape = CircleShape,
                                            color = colors.tertiaryContainer,
                                        ) {
                                            Text(
                                                text = "Auto-enabled · Overpayment",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.onTertiaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    } else if (isSmallDiffSuggestion) {
                                        Surface(
                                            shape = CircleShape,
                                            color = colors.primaryContainer,
                                        ) {
                                            Text(
                                                text = "Suggested · Small difference",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = "Mark as fully settled (round off ${formatLedgerAmount(diffPaise, amountsHidden)})",
                                        style = MaterialTheme.typography.titleSmall.tabular(),
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onSurface,
                                    )
                                }
                                ExpressiveSwitch(
                                    checked = effectiveRoundOff,
                                    enabled = !isToggleLocked,
                                    onCheckedChange = null,
                                )
                            }

                            if (effectiveRoundOff) {
                                val roundOffKind = if (isRoundOffExpense) "Expense" else "Income"
                                val accountLabel = selectedAccount?.name ?: "Account"
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = colors.surface.copy(alpha = 0.72f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    val enteredLabel = if (amountsHidden && !amountManuallyEdited) {
                                        com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK
                                    } else {
                                        formatIndianTrimmedMoney(enteredPaise)
                                    }
                                    Text(
                                        text = "Logs $enteredLabel to $accountLabel + ${if (amountsHidden) com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK else formatIndianTrimmedMoney(diffPaise)} $roundOffKind (${SettlementLedgerManager.SETTLEMENT_ROUNDOFF_CATEGORY_NAME}). Balance becomes ${if (amountsHidden) com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK else "₹0"}.",
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                        color = colors.onSurface,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                                if (isLargeGapWarning) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = colors.errorContainer,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.WarningAmber,
                                                contentDescription = null,
                                                tint = colors.onErrorContainer,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Text(
                                                text = "Large difference (${formatLedgerAmount(diffPaise, amountsHidden)}): verify you intend to write off this full balance rather than record a partial settlement.",
                                                style = MaterialTheme.typography.bodySmall.tabular(),
                                                color = colors.onErrorContainer,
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
                        SpendTrackTonalSelectionField(
                            label = if (isIncoming) "Deposit to" else "Pay from",
                            value = selectedAccount?.name ?: "Select account",
                            supportingText = selectedAccount?.let { acc ->
                                if (amountsHidden) "Balance hidden" else "Balance: ${money(acc.balancePaise)}"
                            },
                            onClick = { accountMenuExpanded = true },
                            shape = LedgerInputShape,
                        )
                        DropdownMenu(
                            expanded = accountMenuExpanded,
                            onDismissRequest = { accountMenuExpanded = false },
                        ) {
                            eligibleAccounts.forEachIndexed { index, acc ->
                                val balanceText = if (amountsHidden) "₹••••" else money(acc.balancePaise)
                                DropdownMenuItem(
                                    text = { Text("${acc.name} ($balanceText)") },
                                    onClick = {
                                        haptics.selection()
                                        selectedAccountId = acc.id
                                        submissionError = null
                                        acknowledgedContext = acknowledgedContext.copy(
                                            accountId = acc.id,
                                            accountBalancePaise = acc.balancePaise,
                                            accountRemoved = false,
                                        )
                                        accountMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                }
            }

            Button(
                onClick = {
                    val account = selectedAccount
                    if (!isSubmitting && !requiresReReview && enteredPaise > 0L && account != null) {
                        isSubmitting = true
                        submissionError = null
                        haptics.confirm()
                        val fingerprint = SettlementSubmissionFingerprint(
                            target = target,
                            direction = if (isIncoming) OwedDirection.OWED_TO_ME else OwedDirection.I_OWE,
                            amountPaise = enteredPaise,
                            accountId = account.id,
                            accountBalancePaise = account.balancePaise,
                            pendingAmountPaise = maxAmountPaise,
                            roundOff = differsFromPending && effectiveRoundOff,
                        )
                        val command = retryCache.commandFor(fingerprint)
                        retryCache.markAttemptDispatched()
                        retryStateRevision += 1
                        coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            val result = try {
                                onConfirm(command)
                            } catch (c: CancellationException) {
                                if (currentCoroutineContext().isActive) {
                                    Result.failure(
                                        IllegalStateException("Settlement submission was interrupted. Review and retry.", c)
                                    )
                                } else {
                                    throw c
                                }
                            }
                            isSubmitting = false
                            if (result.isSuccess) {
                                retryCache.clear()
                                retryStateRevision += 1
                            } else {
                                submissionError = result.exceptionOrNull()?.message
                                    ?: "Unable to save settlement. Review and retry."
                            }
                        }
                    }
                },
                enabled = !isSubmitting && canConfirmRecordNew,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp),
            ) {
                Text(
                    when {
                        amountsHidden && !amountManuallyEdited -> if (!requiresReReview && differsFromPending && effectiveRoundOff) "Confirm & Round off" else "Confirm"
                        amountsHidden && amountText.isBlank() -> "Confirm"
                        !requiresReReview && differsFromPending && effectiveRoundOff -> "Confirm & Round off (${money(enteredPaise)})"
                        else -> "Confirm (${money(enteredPaise)})"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        } else {
            Surface(
                shape = CircleShape,
                color = colors.surfaceContainer,
                border = spendTrackTonalBorder(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search recent transactions (last 90 days)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                            cursorBrush = SolidColor(colors.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = "Search recent transactions (last 90 days)" },
                        )
                    }
                    if (searchQuery.isNotBlank()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            if (filteredEligibleTransactions.isEmpty()) {
                ExpressiveEmptyStateCard(
                    title = "No eligible transactions",
                    message = if (isIncoming) {
                        "No unlinked Income transactions found in the last 90 days."
                    } else {
                        "No unlinked Expense transactions found in the last 90 days."
                    },
                    icon = Icons.Outlined.Link,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                .clip(LedgerInputShape)
                                .clickable(role = Role.Button) {
                                    haptics.selection()
                                    selectedTxId = tx.id
                                    submissionError = null
                                    acknowledgedContext = acknowledgedContext.copy(
                                        tab = SettlementSheetTab.LINK_EXISTING,
                                        selectedTxId = tx.id,
                                        selectedTxAmountPaise = tx.amountPaise,
                                        selectedTxAccountId = tx.accountId,
                                        selectedTxAccountBalancePaise = accountMap[tx.accountId]?.balancePaise,
                                    )
                                },
                            shape = LedgerInputShape,
                            border = if (isSelected) BorderStroke(2.dp, colors.primary) else spendTrackTonalBorder(),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) {
                                    colors.primaryContainer.copy(alpha = 0.35f)
                                } else {
                                    colors.surfaceContainerLow
                                }
                            ),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = formatMaskedTransactionTitle(
                                                transaction = tx,
                                                amountsHidden = amountsHidden,
                                                fallback = "Transaction",
                                            ),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (candidate.isExactAmountMatch || candidate.isBestMatch) {
                                            Surface(
                                                shape = CircleShape,
                                                color = colors.primaryContainer,
                                            ) {
                                                Text(
                                                    text = if (candidate.isExactAmountMatch) "Exact Match" else "Best Match",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colors.onPrimaryContainer,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = if (isIncoming) {
                                                "+${formatLedgerAmount(tx.amountPaise, amountsHidden)}"
                                            } else {
                                                "−${formatLedgerAmount(tx.amountPaise, amountsHidden)}"
                                            },
                                            style = MaterialTheme.typography.titleSmall.tabular(),
                                            fontWeight = FontWeight.Bold,
                                            color = if (isIncoming) colors.primary else colors.onSurface,
                                        )
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = "Selected",
                                                tint = colors.primary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "$accDisplay · ${formatDdMmmYyyy(tx.dateEpochDay)}",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val preview = when {
                                    isOver -> "Exceeds balance by ${formatLedgerAmount(tx.amountPaise - personOwedBalance, amountsHidden)}"
                                    tx.amountPaise == personOwedBalance -> "Fully settles balance"
                                    else -> "Remaining after link: ${formatLedgerAmount(personOwedBalance - tx.amountPaise, amountsHidden)}"
                                }
                                Text(
                                    text = preview,
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = if (isOver) colors.error else colors.secondary,
                                )
                            }
                        }
                    }
                }
            }

            if (selectedCandidate != null && selectedCandidate.transaction.amountPaise > personOwedBalance) {
                val overPaise = selectedCandidate.transaction.amountPaise - personOwedBalance
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.errorContainer,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = colors.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Warning: ${formatLedgerAmount(selectedCandidate.transaction.amountPaise, amountsHidden)} exceeds the current owed balance of ${formatLedgerAmount(personOwedBalance, amountsHidden)} by ${formatLedgerAmount(overPaise, amountsHidden)}.",
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = colors.onErrorContainer,
                        )
                    }
                }
            }

            Button(
                onClick = {
                    val linkFn = onLinkExisting
                    val candidate = selectedCandidate
                    if (!isSubmitting && !requiresReReview && candidate != null) {
                        isSubmitting = true
                        submissionError = null
                        haptics.confirm()
                        coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            val result = try {
                                linkFn(candidate.transaction.id)
                            } catch (c: CancellationException) {
                                if (currentCoroutineContext().isActive) {
                                    Result.failure(
                                        IllegalStateException("Link confirmation was interrupted. Review and retry.", c)
                                    )
                                } else {
                                    throw c
                                }
                            }
                            isSubmitting = false
                            result.onFailure { err ->
                                submissionError = err.message ?: "Unable to link settlement. Review and retry."
                            }
                        }
                    }
                },
                enabled = !isSubmitting && !requiresReReview && selectedCandidate != null,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp),
            ) {
                Text(
                    if (selectedCandidate != null) {
                        "Link & Settle ${formatLedgerAmount(selectedCandidate.transaction.amountPaise, amountsHidden)}"
                    } else {
                        "Select a transaction to link"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LoanOwedActionDialog(onLoan: () -> Unit, onOwed: () -> Unit, onDismiss: () -> Unit) {
    LedgerExpressiveModalSheet(
        title = "Add Entry",
        subtitle = "Choose what to track in your Ledger",
        onDismiss = onDismiss,
        closeContentDescription = "Close add entry chooser",
        modifier = Modifier.testTag("LoanOwedChooserSheet"),
    ) {
        ExpressiveActionCard(
            title = "Loan",
            detail = "Track a loan balance & EMIs",
            onClick = onLoan,
        )
        ExpressiveActionCard(
            title = "Personal Owed",
            detail = "Track money shared between people",
            onClick = onOwed,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpressiveActionCard(title: String, detail: String, onClick: () -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    val interaction = remember { MutableInteractionSource() }
    val isLoan = title == "Loan"
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 72.dp)
            .pressScale(interaction)
            .clip(LedgerCardShape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptics.click()
                onClick()
            },
        shape = LedgerCardShape,
        color = colors.surfaceContainerLow,
        border = spendTrackTonalBorder(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ExpressiveTonalIconBadge(
                icon = if (isLoan) Icons.Rounded.AccountBalance else Icons.Outlined.People,
                contentDescription = null,
                containerColor = if (isLoan) colors.primaryContainer else colors.secondaryContainer,
                contentColor = if (isLoan) colors.onPrimaryContainer else colors.onSecondaryContainer,
                polygon = if (isLoan) MaterialShapes.Cookie9Sided else MaterialShapes.Clover4Leaf,
                size = 46.dp,
                iconSize = 22.dp
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = colors.onSurface)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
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
    val addValidationError = when {
        principal.isNotBlank() && (principalPaise == null || principalPaise <= 0L) ->
            "Original principal must be greater than ₹0.00."
        outstanding.isNotBlank() && (outstandingPaise == null || outstandingPaise < 0L) ->
            "Current outstanding cannot be negative."
        emi.isNotBlank() && (emiPaise == null || emiPaise < 0L) ->
            "EMI cannot be negative."
        interest.trim().startsWith("-") || (interest.isNotBlank() && rateBps == null) ->
            "Interest rate cannot be negative."
        else -> null
    }
    val canSave = name.isNotBlank() &&
        principalPaise != null && principalPaise > 0L &&
        outstandingPaise != null && outstandingPaise >= 0L &&
        emiPaise != null && emiPaise >= 0L &&
        rateBps != null && !interest.trim().startsWith("-")

    LedgerFormScaffold(
        title = "Add Loan",
        subtitle = "Track principal, EMI & payoff progress",
        saveButtonText = "Save Loan",
        saveEnabled = canSave,
        onBack = onBack,
        onSave = {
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
                    includeInNetWorth = includeNetWorth,
                )
            )
        },
    ) {
        ExpressiveSettingsSectionHeader("Details")
        SpendTrackTonalTextField(
            value = name,
            onValueChange = { name = it },
            label = "Loan name",
            shape = LedgerInputShape,
            singleLine = true,
        )
        SpendTrackTonalDateField(
            label = "Next due date",
            dateText = formatDate(dueEpochDay),
            onClick = { showDatePicker = true },
            shape = LedgerInputShape,
        )

        ExpressiveSettingsSectionHeader("Balance")
        LedgerResponsiveFieldPair(
            first = { fieldMod ->
                SpendTrackTonalTextField(
                    value = principal,
                    onValueChange = { principal = it },
                    modifier = fieldMod,
                    label = "Original principal",
                    prefixText = "₹",
                    shape = LedgerInputShape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            },
            second = { fieldMod ->
                SpendTrackTonalTextField(
                    value = outstanding,
                    onValueChange = { outstanding = it },
                    modifier = fieldMod,
                    label = "Current outstanding",
                    prefixText = "₹",
                    shape = LedgerInputShape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            },
        )

        ExpressiveSettingsSectionHeader("Terms")
        LedgerResponsiveFieldPair(
            first = { fieldMod ->
                SpendTrackTonalTextField(
                    value = interest,
                    onValueChange = { interest = it },
                    modifier = fieldMod,
                    label = "Interest rate (%)",
                    shape = LedgerInputShape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            },
            second = { fieldMod ->
                SpendTrackTonalTextField(
                    value = tenure,
                    onValueChange = { tenure = it.filter(Char::isDigit) },
                    modifier = fieldMod,
                    label = "Tenure (mo)",
                    shape = LedgerInputShape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
            },
        )
        SpendTrackTonalTextField(
            value = emi,
            onValueChange = { emi = it },
            label = "EMI",
            prefixText = "₹",
            shape = LedgerInputShape,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
        )

        ExpressiveSettingsSectionHeader("Settings")
        SpendTrackTonalSwitchCard(
            title = "Include in net worth",
            checked = includeNetWorth,
            onCheckedChange = { includeNetWorth = it },
            shape = LedgerInputShape,
        )
        if (addValidationError != null) {
            Text(
                text = addValidationError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        Spacer(Modifier.padding(bottom = 8.dp))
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

@Composable
internal fun AddOwedScreen(people: List<PersonEntity>, onBack: () -> Unit, onSave: (OwedEntity) -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    var person by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var owesMe by remember { mutableStateOf(true) }
    var showPersonSheet by remember { mutableStateOf(false) }

    val parsedPaise = parsePaise(amount)
    val paise = parsedPaise ?: 0L
    val invalidAmount = amount.isNotBlank() && (parsedPaise == null || parsedPaise <= 0L)
    val personOptions = remember(people) {
        people.map { SearchableSheetOption(label = it.name) }
    }
    val selectedPersonIndex = remember(people, person) {
        people.indexOfFirst { it.name == person }
    }
    val canSave = people.any { it.name == person } && paise > 0L

    LedgerFormScaffold(
        title = "Add Owed Entry",
        subtitle = "Track shared IOUs and settlements",
        saveButtonText = "Save Entry",
        saveEnabled = canSave,
        onBack = onBack,
        onSave = {
            haptics.confirm()
            onSave(
                OwedEntity(
                    personName = person,
                    amountPaise = paise,
                    direction = if (owesMe) OwedDirection.OWED_TO_ME else OwedDirection.I_OWE,
                    note = note.trim(),
                )
            )
        },
    ) {
        SpendTrackHeroAmountCard(
            value = amount,
            onValueChange = { amount = it },
            label = "Amount (₹)",
            shape = LedgerInputShape,
        )
        if (invalidAmount) {
            Text(
                text = "Enter an amount greater than ₹0.00.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        SpendTrackTonalConnectedSelector(
            options = listOf(true, false),
            selected = owesMe,
            onSelect = { owesMe = it },
            label = { if (it) "Owes you" else "You owe" },
            modifier = Modifier.fillMaxWidth(),
        )

        SpendTrackTonalSelectionField(
            label = "Person",
            value = person.ifBlank { "Choose person" },
            supportingText = if (people.isEmpty()) "Add a person in Settings → Shared Expenses first." else null,
            enabled = people.isNotEmpty(),
            onClick = { showPersonSheet = true },
            shape = LedgerInputShape,
        )

        SpendTrackTonalTextField(
            value = note,
            onValueChange = { note = it },
            label = "Note",
            placeholder = "Dinner, groceries, split bill...",
            shape = LedgerInputShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            singleLine = true,
        )
    }

    if (showPersonSheet && people.isNotEmpty()) {
        SearchableOptionBottomSheet(
            title = "Select Person",
            options = personOptions,
            selectedIndex = selectedPersonIndex,
            searchPlaceholder = "Search people...",
            onSelect = { index ->
                people.getOrNull(index)?.let { selected ->
                    person = selected.name
                }
            },
            onDismiss = { showPersonSheet = false },
        )
    }
}
