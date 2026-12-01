package com.spendtrack.app.ui.transactions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import com.spendtrack.app.data.local.*
import com.spendtrack.app.ui.DefaultAccountPreferences
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveConnectedButtonGroup
import com.spendtrack.app.ui.components.ExpressiveDateButton
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveSelectionField
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.formatEpochDate
import com.spendtrack.app.ui.formatFullEpochDate
import com.spendtrack.app.ui.parsePaise
import com.spendtrack.app.ui.money
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.recurring.RecurrenceFrequencySelector
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

@Composable
fun AddTransactionScreen(
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    onSaved: (TransactionEntity) -> Unit,
    onCancel: () -> Unit,
    initial: TransactionEntity? = null,
    initialType: TransactionType = initial?.type ?: TransactionType.EXPENSE,
    defaultAccountId: Long? = null,
    onSaveRecurring: ((RecurringTransactionEntity) -> Unit)? = null,
    owedParticipants: List<String> = emptyList(),
    onCreatePerson: (String) -> Unit = {},
    draftId: Long? = null,
    originalNotificationTitle: String? = null,
    originalNotificationText: String? = null,
    originalNotificationApp: String? = null,
    originalNotificationRef: String? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()
    var description by rememberSaveable(initial?.id, draftId) { mutableStateOf(initial?.description.orEmpty()) }
    var amount by rememberSaveable(initial?.id, draftId) {
        mutableStateOf(
            initial?.let { java.math.BigDecimal.valueOf(it.amountPaise, 2).toPlainString() }.orEmpty()
        )
    }
    var transactionType by rememberSaveable(initial?.id, draftId, initialType) { mutableStateOf(initial?.type ?: initialType) }
    var isExcludedFromCalculations by rememberSaveable(initial?.id, draftId) { mutableStateOf(initial?.isExcludedFromCalculations ?: false) }
    var shared by rememberSaveable(initial?.id, draftId) { mutableStateOf(initial?.isShared == true) }
    var originalPreviewExpanded by rememberSaveable(draftId) { mutableStateOf(false) }

    // Multi-participant split state comes from the central people directory.
    val initialSplit = remember(initial?.id) { initial?.splitDetails?.let { SharedExpenseHelper.deserialize(it) } }
    val availableMembers = remember(initial?.id, owedParticipants) {
        val list = mutableStateListOf<String>()
        list.add("You")
        owedParticipants.forEach { name ->
            val trimmed = name.trim()
            if (trimmed.isNotBlank() && !list.any { it.equals(trimmed, ignoreCase = true) }) {
                list.add(trimmed)
            }
        }
        if (initialSplit != null && initialSplit.participants.isNotEmpty()) {
            initialSplit.participants.forEach { name ->
                val trimmed = name.trim()
                if (trimmed.isNotBlank() && !list.any { it.equals(trimmed, ignoreCase = true) }) {
                    list.add(trimmed)
                }
            }
        } else if (initial?.sharedWith?.isNotBlank() == true) {
            initial.sharedWith.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach { name ->
                if (!list.any { it.equals(name, ignoreCase = true) }) {
                    list.add(name)
                }
            }
        }
        list
    }
    val participantSetSaver = remember {
        listSaver<Set<String>, String>(
            save = { it.toList() },
            restore = { it.toSet() }
        )
    }
    var selectedParticipants by rememberSaveable(initial?.id, draftId, stateSaver = participantSetSaver) {
        val set = mutableSetOf<String>()
        if (initialSplit != null && initialSplit.participants.isNotEmpty()) {
            set.addAll(initialSplit.participants)
        } else if (initial?.sharedWith?.isNotBlank() == true) {
            set.add("You")
            set.addAll(initial.sharedWith.split(",").map { it.trim() }.filter { it.isNotBlank() })
        } else {
            set.add("You")
            val firstOther = availableMembers.firstOrNull { !it.equals("You", ignoreCase = true) && !it.equals("Me", ignoreCase = true) }
            if (firstOther != null) {
                set.add(firstOther)
            }
        }
        mutableStateOf(set.toSet())
    }
    var splitMethod by rememberSaveable(initial?.id, draftId) { mutableStateOf(initialSplit?.splitMethod ?: SplitMethod.EQUAL) }
    val customSharesSaver = remember {
        listSaver<SnapshotStateMap<String, String>, String>(
            save = { map -> map.entries.flatMap { listOf(it.key, it.value) } },
            restore = { flat ->
                mutableStateMapOf<String, String>().apply {
                    flat.chunked(2).forEach { pair -> if (pair.size == 2) put(pair[0], pair[1]) }
                }
            }
        )
    }
    val customShares = rememberSaveable(initial?.id, draftId, saver = customSharesSaver) {
        val map = mutableStateMapOf<String, String>()
        if (initialSplit != null && initialSplit.shares.isNotEmpty()) {
            initialSplit.shares.forEach { (name, pa) ->
                map[name] = "%.2f".format(Locale.US, pa / 100.0)
            }
        }
        map
    }
    var showCreateParticipantDialog by rememberSaveable { mutableStateOf(false) }
    var newParticipantName by rememberSaveable { mutableStateOf("") }
    var dateEpochDay by rememberSaveable(initial?.id, draftId) { mutableLongStateOf(initial?.dateEpochDay ?: LocalDate.now().toEpochDay()) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }

    // Recurring options
    var isRecurring by rememberSaveable(initial?.id, draftId) { mutableStateOf(false) }
    var frequency by rememberSaveable(initial?.id, draftId) { mutableStateOf(RecurrenceFrequency.MONTHLY) }
    var hasEndDate by rememberSaveable(initial?.id, draftId) { mutableStateOf(false) }
    var endDateEpochDay by rememberSaveable(initial?.id, draftId) { mutableLongStateOf(LocalDate.now().plusMonths(6).toEpochDay()) }
    var showEndDatePicker by rememberSaveable { mutableStateOf(false) }

    // Account selection for Income/Expense (pre-select default account when adding new transaction)
    var accountIndex by rememberSaveable(initial?.id, draftId, defaultAccountId) {
        mutableIntStateOf(DefaultAccountPreferences.resolveAccountIndex(accounts, initial?.accountId, defaultAccountId))
    }
    // Category selection (only for Income/Expense)
    var categoryIndex by rememberSaveable(initial?.id, draftId, transactionType) { mutableIntStateOf(
        if (transactionType == TransactionType.TRANSFER) 0
        else resolveCategoryIndex(
            categories = categories,
            isIncome = transactionType == TransactionType.INCOME,
            initialCategoryId = initial?.categoryId
        )
    ) }
    var accountMenuExpanded by remember { mutableStateOf(false) }; var categoryMenuExpanded by remember { mutableStateOf(false) }
    // Transfer-specific: source and destination accounts (From defaults to default account for new transfers;
    // when reviewing an incomplete Transfer draft, keep missing side unselected so user picks it explicitly)
    var fromAccountIndex by rememberSaveable(initial?.id, draftId, defaultAccountId) {
        mutableIntStateOf(
            if (initial?.type == TransactionType.TRANSFER) {
                if (initial.accountId > 0L) accounts.indexOfFirst { it.id == initial.accountId } else -1
            } else {
                DefaultAccountPreferences.resolveAccountIndex(accounts, initial?.accountId, defaultAccountId)
            }
        )
    }
    var toAccountIndex by rememberSaveable(initial?.id, draftId, defaultAccountId) {
        mutableIntStateOf(
            if (initial?.type == TransactionType.TRANSFER) {
                initial.destinationAccountId?.let { dstId ->
                    accounts.indexOfFirst { it.id == dstId }
                } ?: -1
            } else if (accounts.size > 1) {
                val srcIdx = DefaultAccountPreferences.resolveAccountIndex(accounts, initial?.accountId, defaultAccountId)
                if (srcIdx == 0) 1 else 0
            } else 0
        )
    }
    var fromMenuExpanded by remember { mutableStateOf(false) }; var toMenuExpanded by remember { mutableStateOf(false) }

    val isTransfer = transactionType == TransactionType.TRANSFER
    val isIncome = transactionType == TransactionType.INCOME
    val filtered = remember(categories, isIncome, initial) {
        filterSelectableCategories(categories, isIncome, initial?.categoryId)
    }
    val accountNames = remember(accounts) { accounts.map { it.name } }
    val categoryNames = remember(filtered) { filtered.map { it.name } }
    val account = accounts.getOrNull(accountIndex.coerceIn(0, (accounts.size - 1).coerceAtLeast(0)))
    val category = filtered.getOrNull(categoryIndex.coerceIn(0, (filtered.size - 1).coerceAtLeast(0)))
    val fromAccount = accounts.getOrNull(fromAccountIndex)
    val toAccount = accounts.getOrNull(toAccountIndex)
    val paise = parsePaise(amount)
    val equalShares = remember(paise, selectedParticipants) {
        SharedExpenseHelper.calculateEqualSplit(paise, selectedParticipants.toList())
    }
    val customSum = remember(customShares.values.toList(), selectedParticipants) {
        selectedParticipants.sumOf { parsePaise(customShares[it].orEmpty()) }
    }
    val isSplitValid = !shared || (
        selectedParticipants.size >= 2 && (
            splitMethod == SplitMethod.EQUAL || (splitMethod == SplitMethod.CUSTOM && customSum == paise)
        )
    )

    val canSave = if (isTransfer) {
        paise > 0 && fromAccount != null && toAccount != null && fromAccount.id != toAccount.id && (!isRecurring || !hasEndDate || endDateEpochDay >= dateEpochDay)
    } else {
        paise > 0 && account != null && category != null && isSplitValid && (!isRecurring || !hasEndDate || endDateEpochDay >= dateEpochDay)
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        ExpressiveScreenHeader(
            title = when {
                draftId != null -> "Review Draft"
                initial == null -> "Add Transaction"
                else -> "Edit Transaction"
            },
            onBack = onCancel
        )
        if (!originalNotificationText.isNullOrBlank() || !originalNotificationTitle.isNullOrBlank()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.selection()
                                originalPreviewExpanded = !originalPreviewExpanded
                            },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Original Notification",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (!originalNotificationApp.isNullOrBlank() || !originalNotificationRef.isNullOrBlank()) {
                                val headerSub = listOfNotNull(
                                    originalNotificationApp?.takeIf { it.isNotBlank() },
                                    originalNotificationRef?.takeIf { it.isNotBlank() }?.let { "Ref: $it" }
                                ).joinToString(" · ")
                                Text(
                                    text = headerSub,
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Icon(
                            imageVector = if (originalPreviewExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (originalPreviewExpanded) "Collapse" else "Expand",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AnimatedVisibility(
                        visible = originalPreviewExpanded,
                        enter = SpendTrackMotion.expandEnter(reducedMotion),
                        exit = SpendTrackMotion.expandExit(reducedMotion),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (!originalNotificationTitle.isNullOrBlank()) {
                                Text(
                                    text = originalNotificationTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            if (!originalNotificationText.isNullOrBlank()) {
                                Text(
                                    text = originalNotificationText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!originalNotificationRef.isNullOrBlank()) {
                                Text(
                                    text = "Ref / UTR: $originalNotificationRef",
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
        ExpressiveConnectedButtonGroup(
            options = listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER),
            selected = transactionType,
            onSelect = { selectedType ->
                transactionType = selectedType
                if (selectedType == TransactionType.TRANSFER) {
                    if (fromAccountIndex < 0 && accounts.isNotEmpty() && initial?.type != TransactionType.TRANSFER) {
                        fromAccountIndex = accountIndex.coerceIn(0, accounts.lastIndex)
                    }
                    if (toAccountIndex < 0 && accounts.size > 1 && initial?.type != TransactionType.TRANSFER) {
                        toAccountIndex = if (fromAccountIndex == 0) 1 else 0
                    }
                } else {
                    categoryIndex = 0
                }
            },
            label = {
                when (it) {
                    TransactionType.EXPENSE -> "Expense"
                    TransactionType.INCOME -> "Income"
                    TransactionType.TRANSFER -> "Transfer"
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = amount,
            onValueChange = { amount = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Amount (₹)") },
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true
        )
        ExpressiveDateButton(
            label = if (isRecurring) "Start Date" else "Date",
            dateText = formatFullEpochDate(dateEpochDay),
            onClick = { showDatePicker = true }
        )
        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Description") },
            shape = MaterialTheme.shapes.medium,
            singleLine = true
        )

        if (isTransfer) {
            // From/To account pickers for transfers
            SelectionMenu(
                "From account",
                fromAccount?.name ?: if (accounts.isEmpty()) "No account" else "Select source account",
                accountNames,
                accountNames.isNotEmpty(),
                fromMenuExpanded,
                { fromMenuExpanded = it }
            ) { fromAccountIndex = it }
            SelectionMenu(
                "To account",
                toAccount?.name ?: if (accounts.isEmpty()) "No account" else "Select destination account",
                accountNames,
                accountNames.isNotEmpty(),
                toMenuExpanded,
                { toMenuExpanded = it }
            ) { toAccountIndex = it }
            if (fromAccount != null && toAccount != null && fromAccount.id == toAccount.id) {
                Text("Source and destination must be different accounts.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        } else {
            // Standard Income/Expense fields
            SelectionMenu("Account", account?.name ?: "No account", accountNames, accountNames.isNotEmpty(), accountMenuExpanded, { accountMenuExpanded = it }) { accountIndex = it }
            SelectionMenu("Category", category?.name ?: "No matching category", categoryNames, categoryNames.isNotEmpty(), categoryMenuExpanded, { categoryMenuExpanded = it }) { categoryIndex = it }
            if (!isIncome) {
                Column(Modifier.fillMaxWidth().animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { haptics.selection(); shared = !shared }
                            .padding(vertical = 4.dp)
                    ) {
                        Checkbox(checked = shared, onCheckedChange = { haptics.selection(); shared = it })
                        Spacer(Modifier.width(8.dp))
                        Text("Shared expense", style = MaterialTheme.typography.bodyLarge)
                    }
                    AnimatedVisibility(
                        visible = shared,
                        enter = SpendTrackMotion.expandEnter(reducedMotion),
                        exit = SpendTrackMotion.expandExit(reducedMotion),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Participants", style = MaterialTheme.typography.titleSmall)
                            // Chips for group members with + Create New as last option
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                availableMembers.forEach { member ->
                                    val isSelected = selectedParticipants.contains(member)
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            haptics.selection()
                                            selectedParticipants = if (isSelected) {
                                                if (selectedParticipants.size > 1) selectedParticipants - member else selectedParticipants
                                            } else {
                                                selectedParticipants + member
                                            }
                                        },
                                        label = { Text(member) },
                                        leadingIcon = if (isSelected) {
                                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        } else null
                                    )
                                }
                                AssistChip(
                                    onClick = {
                                        haptics.click()
                                        showCreateParticipantDialog = true
                                    },
                                    label = { Text("+ Create New") },
                                    colors = AssistChipDefaults.assistChipColors(
                                        labelColor = MaterialTheme.colorScheme.primary
                                    )
                                )
                            }
                            if (selectedParticipants.size < 2) {
                                Text(
                                    "Select or add at least one other participant to split with.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            // Split Method selector
                            ExpressiveConnectedButtonGroup(
                                options = listOf(SplitMethod.EQUAL, SplitMethod.CUSTOM),
                                selected = splitMethod,
                                onSelect = { splitMethod = it },
                                label = { if (it == SplitMethod.EQUAL) "Equal Split" else "Custom Split" },
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (splitMethod == SplitMethod.EQUAL) {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.extraLarge,
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                                ) {
                                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("Calculated Shares (${selectedParticipants.size} people):", style = MaterialTheme.typography.labelMedium)
                                        selectedParticipants.forEach { person ->
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text(person, style = MaterialTheme.typography.bodyMedium)
                                                Text(money(equalShares[person] ?: 0L), style = MaterialTheme.typography.bodyMedium.tabular(), fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                }
                            } else {
                                // Custom Split fields
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Enter each person's share:", style = MaterialTheme.typography.labelMedium)
                                    selectedParticipants.forEach { person ->
                                        OutlinedTextField(
                                            value = customShares[person] ?: "",
                                            onValueChange = { customShares[person] = it },
                                            modifier = Modifier.fillMaxWidth(),
                                            label = { Text("$person's share (₹)") },
                                            shape = MaterialTheme.shapes.medium,
                                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true
                                        )
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Total allocated:", style = MaterialTheme.typography.bodySmall)
                                        Text("${money(customSum)} of ${money(paise)}", style = MaterialTheme.typography.bodySmall.tabular(), color = if (customSum == paise) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                                    }
                                    if (customSum != paise) {
                                        Text("Shares must equal the transaction amount.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { haptics.selection(); isExcludedFromCalculations = !isExcludedFromCalculations }
                .padding(vertical = 4.dp)
        ) {
            Checkbox(
                checked = isExcludedFromCalculations,
                onCheckedChange = { haptics.selection(); isExcludedFromCalculations = it }
            )
            Spacer(Modifier.width(8.dp))
            Text("Exclude from calculations", style = MaterialTheme.typography.bodyLarge)
        }

        if (onSaveRecurring != null) {
            TransactionToggleCard(
                title = "Make Recurring",
                description = "Automatically creates transactions on schedule",
                checked = isRecurring,
                onCheckedChange = { haptics.selection(); isRecurring = it }
            ) {
                    AnimatedVisibility(
                        visible = isRecurring,
                        enter = SpendTrackMotion.expandEnter(reducedMotion),
                        exit = SpendTrackMotion.expandExit(reducedMotion),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Frequency", style = MaterialTheme.typography.bodyMedium)
                            RecurrenceFrequencySelector(
                                selectedFrequency = frequency,
                                onFrequencySelected = { frequency = it }
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Set End Date", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = hasEndDate, onCheckedChange = { haptics.selection(); hasEndDate = it })
                            }
                            AnimatedVisibility(
                                visible = hasEndDate,
                                enter = SpendTrackMotion.expandEnter(reducedMotion),
                                exit = SpendTrackMotion.expandExit(reducedMotion),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ExpressiveDateButton(
                                        label = "End Date",
                                        dateText = formatFullEpochDate(endDateEpochDay),
                                        onClick = { showEndDatePicker = true }
                                    )
                                    if (endDateEpochDay < dateEpochDay) {
                                        Text("End date cannot be before start date.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            val summary = RecurringTransactionScheduler.formatRecurrenceSummary(
                                frequency = frequency,
                                startDate = LocalDate.ofEpochDay(dateEpochDay),
                                endDate = if (hasEndDate) LocalDate.ofEpochDay(endDateEpochDay) else null
                            )
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
            }
        }

        Spacer(Modifier.height(16.dp))
        @OptIn(ExperimentalMaterial3ExpressiveApi::class)
        val saveInteraction = remember { MutableInteractionSource() }
        @OptIn(ExperimentalMaterial3ExpressiveApi::class)
        Button({
            haptics.confirm()

            val resolvedRecordAsIncome = if (isIncome) (category?.recordAsIncome ?: initial?.recordAsIncome ?: true) else true

            val finalSplitDetails = if (shared && !isIncome && !isTransfer) {
                val sharesPaise = if (splitMethod == SplitMethod.EQUAL) {
                    equalShares
                } else {
                    selectedParticipants.associateWith { parsePaise(customShares[it].orEmpty()) }
                }
                SharedExpenseHelper.serialize(
                    SplitDetails(
                        payer = "You",
                        splitMethod = splitMethod,
                        participants = selectedParticipants.toList(),
                        shares = sharesPaise
                    )
                )
            } else ""

            val finalSharedWith = if (shared && !isIncome && !isTransfer) {
                selectedParticipants.filter {
                    !it.equals("You", ignoreCase = true) &&
                    !it.equals("Me", ignoreCase = true)
                }.joinToString(", ")
            } else ""

            val myShareFinal = if (shared && !isIncome && !isTransfer) {
                if (splitMethod == SplitMethod.EQUAL) {
                    equalShares["You"] ?: equalShares["Me"]
                        ?: if (selectedParticipants.isNotEmpty()) paise / selectedParticipants.size else paise
                } else {
                    parsePaise(customShares["You"] ?: customShares["Me"].orEmpty())
                }
            } else null

            if (isRecurring && onSaveRecurring != null) {
                val recurring = RecurringTransactionEntity(
                    description = description.trim(),
                    amountPaise = paise,
                    categoryId = if (isTransfer) 0 else category!!.id,
                    accountId = if (isTransfer) fromAccount!!.id else account!!.id,
                    type = transactionType,
                    frequency = frequency,
                    startDateEpochDay = dateEpochDay,
                    endDateEpochDay = if (hasEndDate) endDateEpochDay else null,
                    nextOccurrenceEpochDay = dateEpochDay,
                    isEnabled = true,
                    isShared = shared && !isIncome && !isTransfer,
                    mySharePaise = myShareFinal,
                    sharedWith = finalSharedWith,
                    destinationAccountId = if (isTransfer) toAccount!!.id else null,
                )
                onSaveRecurring(recurring)
                if (initial != null) {
                    if (isTransfer) {
                        val fromId = fromAccount?.id ?: initial.accountId
                        val toId = toAccount?.id ?: initial.destinationAccountId
                        onSaved(
                            TransactionEntity(
                                id = initial.id,
                                dateEpochDay = dateEpochDay,
                                description = description.trim(),
                                amountPaise = paise,
                                categoryId = 0,
                                accountId = fromId,
                                type = TransactionType.TRANSFER,
                                destinationAccountId = toId,
                                isExcludedFromCalculations = isExcludedFromCalculations
                            )
                        )
                    } else {
                        val accId = account?.id ?: initial.accountId
                        val catId = category?.id ?: initial.categoryId
                        onSaved(
                            TransactionEntity(
                                id = initial.id,
                                dateEpochDay = dateEpochDay,
                                description = description.trim(),
                                amountPaise = paise,
                                categoryId = catId,
                                accountId = accId,
                                type = if (isIncome) TransactionType.INCOME else TransactionType.EXPENSE,
                                isShared = shared && !isIncome,
                                mySharePaise = myShareFinal,
                                sharedWith = finalSharedWith,
                                isExcludedFromCalculations = isExcludedFromCalculations,
                                splitDetails = finalSplitDetails,
                                recordAsIncome = resolvedRecordAsIncome
                            )
                        )
                    }
                }
            } else if (isTransfer) {
                val fromId = fromAccount?.id ?: initial?.accountId ?: 0L
                val toId = toAccount?.id ?: initial?.destinationAccountId
                onSaved(
                    TransactionEntity(
                        id = initial?.id ?: 0,
                        dateEpochDay = dateEpochDay,
                        description = description.trim(),
                        amountPaise = paise,
                        categoryId = 0,
                        accountId = fromId,
                        type = TransactionType.TRANSFER,
                        destinationAccountId = toId,
                        isExcludedFromCalculations = isExcludedFromCalculations,
                        recordAsIncome = true
                    )
                )
            } else {
                val accId = account?.id ?: initial?.accountId ?: 0L
                val catId = category?.id ?: initial?.categoryId ?: 0L
                onSaved(
                    TransactionEntity(
                        id = initial?.id ?: 0,
                        dateEpochDay = dateEpochDay,
                        description = description.trim(),
                        amountPaise = paise,
                        categoryId = catId,
                        accountId = accId,
                        type = if (isIncome) TransactionType.INCOME else TransactionType.EXPENSE,
                        isShared = shared && !isIncome,
                        mySharePaise = myShareFinal,
                        sharedWith = finalSharedWith,
                        isExcludedFromCalculations = isExcludedFromCalculations,
                        splitDetails = finalSplitDetails,
                        recordAsIncome = resolvedRecordAsIncome
                    )
                )
            }
        },
        modifier = Modifier.fillMaxWidth().height(54.dp).pressScale(saveInteraction),
        enabled = canSave,
        shapes = ButtonDefaults.shapes(),
        interactionSource = saveInteraction
        ) {
            Text(
                when {
                    isRecurring -> "Save Recurring Schedule"
                    draftId != null -> "Approve & Save"
                    initial == null -> "Save Transaction"
                    else -> "Save Changes"
                }
            )
        }
        Spacer(Modifier.height(32.dp))
    }
    if (showDatePicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = LocalDate.ofEpochDay(dateEpochDay).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(onDismissRequest = { showDatePicker = false }, confirmButton = { TextButton({ haptics.confirm(); pickerState.selectedDateMillis?.let { dateEpochDay = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() }; showDatePicker = false }) { Text("OK") } }, dismissButton = { TextButton({ showDatePicker = false }) { Text("Cancel") } }) { DatePicker(state = pickerState) }
    }
    if (showEndDatePicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = LocalDate.ofEpochDay(endDateEpochDay).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(onDismissRequest = { showEndDatePicker = false }, confirmButton = { TextButton({ haptics.confirm(); pickerState.selectedDateMillis?.let { endDateEpochDay = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() }; showEndDatePicker = false }) { Text("OK") } }, dismissButton = { TextButton({ showEndDatePicker = false }) { Text("Cancel") } }) { DatePicker(state = pickerState) }
    }
    if (showCreateParticipantDialog) {
        @OptIn(ExperimentalMaterial3ExpressiveApi::class)
        AlertDialog(
            onDismissRequest = { showCreateParticipantDialog = false; newParticipantName = "" },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("New Participant", style = MaterialTheme.typography.titleLarge) },
            text = {
                OutlinedTextField(
                    value = newParticipantName,
                    onValueChange = { newParticipantName = it },
                    label = { Text("Name") },
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = newParticipantName.trim()
                        if (name.isNotBlank()) {
                            haptics.confirm()
                            val canonical = availableMembers.firstOrNull { it.equals(name, ignoreCase = true) } ?: name
                            if (!availableMembers.any { it.equals(name, ignoreCase = true) }) availableMembers.add(name)
                            onCreatePerson(name)
                            selectedParticipants = selectedParticipants + canonical
                            showCreateParticipantDialog = false
                            newParticipantName = ""
                        }
                    },
                    enabled = newParticipantName.trim().isNotBlank(),
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateParticipantDialog = false; newParticipantName = "" }, shapes = ButtonDefaults.shapes()) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun TransactionToggleCard(
    title: String,
    description: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    content: @Composable ColumnScope.() -> Unit = {}
) {
    val reducedMotion = rememberReducedMotionEnabled()
    Card(
        modifier = Modifier.fillMaxWidth().animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                    if (!description.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Switch(checked = checked, onCheckedChange = onCheckedChange)
            }
            content()
        }
    }
}

@Composable private fun SelectionMenu(label: String, value: String, options: List<String>, enabled: Boolean, expanded: Boolean, setExpanded: (Boolean) -> Unit, select: (Int) -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    Box(Modifier.fillMaxWidth()) {
        ExpressiveSelectionField(
            label = label,
            value = value,
            expanded = expanded,
            onClick = { if (enabled) setExpanded(true) }
        )
        DropdownMenu(expanded, { setExpanded(false) }) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(text = { Text(option) }, onClick = { haptics.selection(); select(index); setExpanded(false) })
            }
        }
    }
}

internal fun filterSelectableCategories(
    categories: List<CategoryEntity>,
    isIncome: Boolean,
    initialCategoryId: Long?,
): List<CategoryEntity> = categories.filter {
    it.isIncomeCategory == isIncome && (!it.isDisabled || it.id == initialCategoryId)
}

internal fun resolveCategoryIndex(
    categories: List<CategoryEntity>,
    isIncome: Boolean,
    initialCategoryId: Long?,
): Int = filterSelectableCategories(categories, isIncome, initialCategoryId)
    .indexOfFirst { it.id == initialCategoryId }
    .coerceAtLeast(0)
