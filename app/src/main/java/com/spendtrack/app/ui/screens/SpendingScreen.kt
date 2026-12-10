package com.spendtrack.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.repository.SettlementDeleteMode
import com.spendtrack.app.data.repository.SettlementDeletePolicy
import com.spendtrack.app.data.repository.SettlementRoundOffPolicy
import com.spendtrack.app.ui.TransactionCard
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.charts.SpendingAnalyticsCard
import com.spendtrack.app.ui.components.ExpressiveConnectedButtonGroup
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.filterSpendingCategoryOptions
import com.spendtrack.app.domain.formatPaiseInput
import com.spendtrack.app.domain.money
import com.spendtrack.app.domain.parsePaise
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.notifications.PendingDraftsBanner
import com.spendtrack.app.ui.resolveLinkedSettlementPersonByTxId
import com.spendtrack.app.ui.spending.CustomDateRangeDialog
import com.spendtrack.app.ui.spending.DateFilterType
import com.spendtrack.app.ui.spending.TransactionAmountRange
import com.spendtrack.app.ui.spending.TransactionDateFilter
import com.spendtrack.app.ui.spending.TransactionKindFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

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
    onModalVisibilityChange: (Boolean) -> Unit = {}
) {
    val haptics = rememberSpendTrackHaptics()
    val coroutineScope = rememberCoroutineScope()
    var categoryExpanded by remember { mutableStateOf(false) }
    var dateExpanded by remember { mutableStateOf(false) }
    var accountExpanded by remember { mutableStateOf(false) }
    var showCustomDateRangeDialog by remember { mutableStateOf(false) }
    var showAmountRangeDialog by remember { mutableStateOf(false) }
    var deletingLinkedTx by remember { mutableStateOf<Triple<TransactionEntity, String?, SettlementDeletePolicy>?>(null) }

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
    val linkedSettlementByTxId by produceState(
        initialValue = emptyMap<Long, String>(),
        owed, settlementAllocations, transactions, people
    ) {
        value = withContext(Dispatchers.Default) {
            resolveLinkedSettlementPersonByTxId(owed, settlementAllocations, transactions, people)
        }
    }

    val visible by produceState(
        initialValue = emptyList(),
        transactions, query, categoryFilter, accountFilter, kindFilter, amountRange, dateFilter, categories, accounts
    ) {
        value = withContext(Dispatchers.Default) {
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
    }
    val today = remember { LocalDate.now() }
    val currentWeekMondayEpoch = remember(today) {
        today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()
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
            delay(2600)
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
        val validMinimum = minimumAmountText.isBlank() || (minPaise != null && minimum.signum() >= 0)
        val validMaximum = maximumAmountText.isBlank() || (maxPaise != null && maximum.signum() >= 0)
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
    deletingLinkedTx?.let { (tx, linkedPersonName, deletePolicy) ->
        val pairedSibling = deletePolicy.pairedSibling
        val hasPairedGroup = pairedSibling != null
        val allowSingleDelete = deletePolicy.mode == SettlementDeleteMode.PAIR_ALLOW_BOTH_OR_SELECTED
        val targetPerson = linkedPersonName ?: "this person"
        @OptIn(ExperimentalMaterial3ExpressiveApi::class)
        AlertDialog(
            onDismissRequest = { deletingLinkedTx = null },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    text = when (deletePolicy.mode) {
                        SettlementDeleteMode.PAIR_ATOMIC_ONLY -> "Delete Overpayment Settlement Pair?"
                        SettlementDeleteMode.PAIR_ALLOW_BOTH_OR_SELECTED -> "Delete Settlement & Round-off?"
                        SettlementDeleteMode.LINKED_SINGLE -> {
                            if (tx.isSettlementRoundoff) "Delete Round-off Entry?" else "Delete Linked Transaction?"
                        }
                        SettlementDeleteMode.STANDARD -> "Delete Transaction?"
                    },
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                val msg = when (deletePolicy.mode) {
                    SettlementDeleteMode.PAIR_ATOMIC_ONLY -> {
                        val siblingDesc = pairedSibling?.description?.ifBlank { "Paired entry" } ?: "Paired entry"
                        val siblingAmount = pairedSibling?.amountPaise ?: 0L
                        val originalNote = tx.originalPendingPaise?.let { " Restores original ${money(it)} pending balance for $targetPerson." }.orEmpty()
                        "This overpayment settlement and its round-off entry are locked together so cash never becomes untracked in P&L:\n• Selected: ${tx.description.ifBlank { "Settlement" }} (${money(tx.amountPaise)})\n• Linked: $siblingDesc (${money(siblingAmount)})\n\nDeleting will atomically remove both entries and restore the ledger.$originalNote"
                    }
                    SettlementDeleteMode.PAIR_ALLOW_BOTH_OR_SELECTED -> {
                        val siblingDesc = pairedSibling?.description?.ifBlank { "Paired entry" } ?: "Paired entry"
                        val siblingAmount = pairedSibling?.amountPaise ?: 0L
                        val originalNote = tx.originalPendingPaise?.let { " Restores original ${money(it)} pending balance for $targetPerson." }.orEmpty()
                        "This entry is paired via settlement round-off:\n• Selected: ${tx.description.ifBlank { "Settlement" }} (${money(tx.amountPaise)})\n• Linked: $siblingDesc (${money(siblingAmount)})\n\nDelete both linked entries together (recommended to avoid orphaned round-offs), or delete only the selected entry?$originalNote"
                    }
                    else -> if (tx.isSettlementRoundoff) {
                        "Deleting \"${tx.description.ifBlank { "this round-off" }}\" (${money(tx.amountPaise)}) will undo the write-off and restore $targetPerson's pending balance. No wallet balance will change."
                    } else {
                        "Deleting \"${tx.description.ifBlank { "this transaction" }}\" (${money(tx.amountPaise)}) will also remove its linked Personal Ledger settlement for $targetPerson and restore their owed balance."
                    }
                }
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptics.reject()
                        remove(tx.id, hasPairedGroup)
                        deletingLinkedTx = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(if (hasPairedGroup) "Delete Both" else "Delete & Restore")
                }
            },
            dismissButton = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (allowSingleDelete) {
                        TextButton(
                            onClick = {
                                haptics.reject()
                                remove(tx.id, false)
                                deletingLinkedTx = null
                            },
                            shapes = ButtonDefaults.shapes()
                        ) {
                            Text("Only Selected")
                        }
                    }
                    TextButton(
                        onClick = { haptics.click(); deletingLinkedTx = null },
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text("Cancel")
                    }
                }
            }
        )
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = LocalIndication.current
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
                        filterSpendingCategoryOptions(categories, kindFilter).forEach { category ->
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
            val linkedPersonName = linkedSettlementByTxId[t.id]
            TransactionCard(
                transaction = t,
                accounts = accounts,
                categories = categories,
                accountMap = accountMap,
                categoryMap = categoryMap,
                onEdit = onEdit,
                onDelete = { txId ->
                    val policy = SettlementRoundOffPolicy.resolveDeletePolicy(t, transactions, linkedPersonName)
                    if (policy.mode != SettlementDeleteMode.STANDARD) {
                        deletingLinkedTx = Triple(t, linkedPersonName, policy)
                    } else {
                        remove(txId, false)
                    }
                },
                isHighlighted = t.id == focusedTransactionId,
                linkedSettlementPersonName = linkedPersonName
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

private fun TransactionAmountRange.toLabel(): String = when {
    minimumPaise != null && maximumPaise != null -> "${money(minimumPaise)} – ${money(maximumPaise)}"
    minimumPaise != null -> "From ${money(minimumPaise)}"
    maximumPaise != null -> "Up to ${money(maximumPaise)}"
    else -> "Amount Range"
}
