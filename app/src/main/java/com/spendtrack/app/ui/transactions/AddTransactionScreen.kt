package com.spendtrack.app.ui.transactions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.SettlementRoundOffPolicy
import com.spendtrack.app.domain.EligibleSettlementPerson
import com.spendtrack.app.domain.PersonLedgerSummary
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.domain.SettlementTransactionMatcher
import com.spendtrack.app.domain.money
import com.spendtrack.app.domain.parsePaise
import com.spendtrack.app.ui.DefaultAccountPreferences
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveConnectedButtonGroup
import com.spendtrack.app.ui.components.ExpressiveDateButton
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveSelectionField
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.formatFullEpochDate
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.recurring.RecurrenceFrequencySelector
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
    people: List<PersonEntity> = emptyList(),
    owedEntries: List<OwedEntity> = emptyList(),
    linkedSettlement: OwedEntity? = null,
    linkedSettlementAllocations: List<com.spendtrack.app.data.local.SettlementAllocationEntity> = emptyList(),
    initialLinkPersonId: Long? = null,
    hasExplicitInitialLinkChoice: Boolean = false,
    onUnlinkSettlement: ((Long) -> Unit)? = null,
    onSavedWithSettlementLink: ((TransactionEntity, Long?) -> Unit)? = null,
    onSaveEditWithRecurring: ((TransactionEntity, RecurringTransactionEntity) -> Unit)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()
    val context = LocalContext.current
    val amountsHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val fontScale = LocalDensity.current.fontScale
    val largeFontMode = fontScale > 1.3f
    val connectedGroupHeight = if (largeFontMode) 48.dp else 42.dp
    val connectedGroupTextStyle = if (largeFontMode) {
        MaterialTheme.typography.labelLarge.copy(fontSize = (18f / fontScale).coerceAtLeast(9f).sp)
    } else {
        MaterialTheme.typography.labelLarge
    }
    val connectedGroupPadding = if (largeFontMode) {
        PaddingValues(horizontal = 4.dp, vertical = 0.dp)
    } else {
        PaddingValues(horizontal = 12.dp, vertical = 0.dp)
    }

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
    val initialSplit = remember(initial?.id, initial?.splitDetails) {
        initial?.splitDetails?.let { SharedExpenseHelper.deserialize(it) }
    }
    val availableMembers = remember(initial?.id, initial?.splitDetails, initial?.sharedWith, owedParticipants) {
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
    fun initialParticipantSet(split: SplitDetails?, tx: TransactionEntity?, members: List<String>): Set<String> {
        val set = mutableSetOf<String>()
        if (split != null && split.participants.isNotEmpty()) {
            set.addAll(split.participants)
        } else if (tx?.sharedWith?.isNotBlank() == true) {
            set.add("You")
            set.addAll(tx.sharedWith.split(",").map { it.trim() }.filter { it.isNotBlank() })
        } else {
            set.add("You")
            val firstOther = members.firstOrNull { !it.equals("You", ignoreCase = true) && !it.equals("Me", ignoreCase = true) }
            if (firstOther != null) {
                set.add(firstOther)
            }
        }
        return set.toSet()
    }
    var selectedParticipants by rememberSaveable(initial?.id, draftId, stateSaver = participantSetSaver) {
        mutableStateOf(initialParticipantSet(initialSplit, initial, availableMembers))
    }
    var lastSyncedParticipants by rememberSaveable(initial?.id, draftId, stateSaver = participantSetSaver) {
        mutableStateOf(initialParticipantSet(initialSplit, initial, availableMembers))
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
    LaunchedEffect(initial?.id, initial?.splitDetails, initial?.sharedWith) {
        if (initial == null || draftId != null) return@LaunchedEffect
        val latestParticipants = initialParticipantSet(initialSplit, initial, availableMembers)
        if (latestParticipants != lastSyncedParticipants) {
            if (selectedParticipants == lastSyncedParticipants) {
                selectedParticipants = latestParticipants
            } else {
                val removed = (lastSyncedParticipants - latestParticipants).singleOrNull()
                val added = (latestParticipants - lastSyncedParticipants).singleOrNull()
                if (removed != null && added != null && removed in selectedParticipants) {
                    selectedParticipants = (selectedParticipants - removed) + added
                    customShares.remove(removed)?.let { shareText ->
                        customShares[added] = shareText
                    }
                }
            }
            if (initialSplit != null && initialSplit.shares.isNotEmpty() && selectedParticipants == latestParticipants) {
                customShares.clear()
                initialSplit.shares.forEach { (name, pa) ->
                    customShares[name] = "%.2f".format(Locale.US, pa / 100.0)
                }
            }
            lastSyncedParticipants = latestParticipants
        }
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

    val isTransfer = transactionType == TransactionType.TRANSFER
    val isIncome = transactionType == TransactionType.INCOME
    val isEditExisting = initial != null && initial.id > 0L && draftId == null
    val isDraftReview = draftId != null
    val isRoundOffTx = initial?.isSettlementRoundoff == true
    val isGroupedSettlementCashTx = isEditExisting && !isRoundOffTx && !initial.settlementGroupId.isNullOrBlank()
    val isAmountOrTypeOrAccountLocked = isRoundOffTx || isGroupedSettlementCashTx
    val canMakeRecurring = if (isEditExisting) onSaveEditWithRecurring != null else onSaveRecurring != null

    // Account selection for Income/Expense (excludes Slice Atom pockets; pre-selects default non-Atom account)
    val selectableSingleAccounts = remember(accounts, isIncome, isEditExisting, initial?.id, initial?.accountId, initial?.description) {
        if (isIncome) {
            val allowInterestId = if (isEditExisting && initial.description.let { SavingsInterestCalculator.isAutomatedInterestDescription(it) }) {
                initial.accountId
            } else null
            SliceAccountPolicy.filterIncomeAccounts(accounts, allowExistingInterestAccountId = allowInterestId)
        } else {
            val allowLegacyExpenseId = if (isEditExisting) initial.accountId else null
            SliceAccountPolicy.filterExpenseAccounts(accounts, allowExistingAccountId = allowLegacyExpenseId)
        }
    }
    var selectedAccountId by rememberSaveable(initial?.id, draftId, defaultAccountId) {
        val resolved = selectableSingleAccounts.getOrNull(
            DefaultAccountPreferences.resolveAccountIndex(selectableSingleAccounts, initial?.accountId, defaultAccountId)
        )
        mutableStateOf(resolved?.id)
    }
    // Category selection (only for Income/Expense)
    var categoryIndex by rememberSaveable(initial?.id, draftId, transactionType, categories) {
        mutableIntStateOf(
            if (transactionType == TransactionType.TRANSFER) 0
            else resolveCategoryIndex(
                categories = categories,
                isIncome = transactionType == TransactionType.INCOME,
                initialCategoryId = initial?.categoryId
            )
        )
    }
    var accountMenuExpanded by remember { mutableStateOf(false) }
    var categoryMenuExpanded by remember { mutableStateOf(false) }
    // Transfer-specific: source and destination accounts (From allows all accounts; To shows Slice Atom only when From is main Slice savings)
    val transferFromAccounts = remember(accounts) {
        SliceAccountPolicy.filterTransferSourceAccounts(accounts)
    }
    var selectedFromAccountId by rememberSaveable(initial?.id, draftId, defaultAccountId) {
        val initFromId = if (initial?.type == TransactionType.TRANSFER) {
            initial.accountId.takeIf { id -> id > 0L && transferFromAccounts.any { it.id == id } }
        } else {
            transferFromAccounts.getOrNull(
                DefaultAccountPreferences.resolveAccountIndex(transferFromAccounts, initial?.accountId, defaultAccountId)
            )?.id
        }
        mutableStateOf(initFromId)
    }
    val fromAccount = remember(transferFromAccounts, selectedFromAccountId) {
        transferFromAccounts.firstOrNull { it.id == selectedFromAccountId }
    }
    val transferToAccounts = remember(accounts, fromAccount) {
        SliceAccountPolicy.filterTransferDestinationAccounts(accounts, fromAccount)
    }
    var selectedToAccountId by rememberSaveable(initial?.id, draftId, defaultAccountId) {
        val initToId = if (initial?.type == TransactionType.TRANSFER) {
            val initFrom = initial.accountId.takeIf { it > 0L }?.let { fid -> accounts.firstOrNull { it.id == fid } }
            val eligible = SliceAccountPolicy.filterTransferDestinationAccounts(accounts, initFrom)
            initial.destinationAccountId?.takeIf { dstId -> eligible.any { it.id == dstId } }
        } else {
            val initFrom = transferFromAccounts.getOrNull(
                DefaultAccountPreferences.resolveAccountIndex(transferFromAccounts, initial?.accountId, defaultAccountId)
            )
            val eligible = SliceAccountPolicy.filterTransferDestinationAccounts(accounts, initFrom)
            (eligible.firstOrNull { it.id != initFrom?.id } ?: eligible.firstOrNull())?.id
        }
        mutableStateOf(initToId)
    }
    var fromMenuExpanded by remember { mutableStateOf(false) }
    var toMenuExpanded by remember { mutableStateOf(false) }

    val dbLinkedPerson = remember(linkedSettlement, linkedSettlementAllocations, owedEntries, people, initial?.id, initial?.isShared) {
        val owedById = owedEntries.associateBy { it.id }
        val resolvedFromOwed = linkedSettlementAllocations.mapNotNull { alloc ->
            owedById[alloc.owedId]?.personName?.takeIf { it.isNotBlank() }
        }
        val carryOwedName = if (linkedSettlement == null && initial != null && !initial.isShared) {
            owedEntries.firstOrNull { it.sourceTransactionId == initial.id }?.personName
        } else {
            null
        }
        val personName = resolvedFromOwed.firstOrNull()
            ?: linkedSettlement?.personName
            ?: carryOwedName
            ?: linkedSettlementAllocations.firstOrNull()?.personName
        personName?.let { name ->
            val key = PersonalLedgerCalculator.normalizePersonKey(name)
            people.firstOrNull { it.normalizedName == key }
        }
    }
    val hasActiveDbLink = linkedSettlementAllocations.isNotEmpty() || linkedSettlement != null
    var stagedLinkPersonId by rememberSaveable(initial?.id, draftId, initialLinkPersonId) {
        mutableStateOf(initialLinkPersonId)
    }
    var unlinkedInSession by rememberSaveable(initial?.id, draftId) { mutableStateOf(false) }
    var priorExcludedFromCalculations by rememberSaveable(initial?.id, draftId) { mutableStateOf<Boolean?>(null) }
    var showLinkPersonSheet by rememberSaveable { mutableStateOf(false) }
    var typeBlockedWarning by remember { mutableStateOf(false) }

    val activeLinkedPersonId: Long? = if (isTransfer) {
        null
    } else {
        stagedLinkPersonId ?: if (!unlinkedInSession) dbLinkedPerson?.id else null
    }
    val activeLinkedPerson: PersonEntity? = remember(activeLinkedPersonId, people) {
        activeLinkedPersonId?.let { id -> people.firstOrNull { it.id == id } }
    }
    val isSettlementLinked = activeLinkedPerson != null

    fun stageSettlementLink(personId: Long) {
        if (!isSettlementLinked && priorExcludedFromCalculations == null) {
            priorExcludedFromCalculations = isExcludedFromCalculations
        }
        stagedLinkPersonId = personId
        unlinkedInSession = false
        isExcludedFromCalculations = true
        isRecurring = false
    }

    fun clearSettlementLink(existingTxId: Long = 0L) {
        if (hasActiveDbLink && existingTxId > 0L && stagedLinkPersonId == null) {
            onUnlinkSettlement?.invoke(existingTxId)
        }
        stagedLinkPersonId = null
        unlinkedInSession = true
        typeBlockedWarning = false
        priorExcludedFromCalculations?.let { isExcludedFromCalculations = it }
        priorExcludedFromCalculations = null
    }

    LaunchedEffect(isSettlementLinked) {
        if (isSettlementLinked) {
            if (isRecurring) isRecurring = false
            if (shared) shared = false
        } else {
            typeBlockedWarning = false
        }
    }
    LaunchedEffect(initialLinkPersonId) {
        if (initialLinkPersonId != null && !unlinkedInSession) {
            if (priorExcludedFromCalculations == null) {
                priorExcludedFromCalculations = isExcludedFromCalculations
                stagedLinkPersonId = initialLinkPersonId
                isExcludedFromCalculations = true
            }
        }
    }

    val filtered = remember(categories, isIncome, initial) {
        filterSelectableCategories(categories, isIncome, initial?.categoryId)
    }
    val singleAccountNames = remember(selectableSingleAccounts) { selectableSingleAccounts.map { it.name } }
    val fromAccountNames = remember(transferFromAccounts) { transferFromAccounts.map { it.name } }
    val toAccountNames = remember(transferToAccounts) { transferToAccounts.map { it.name } }
    val categoryNames = remember(filtered) { filtered.map { it.name } }
    val account = remember(selectableSingleAccounts, selectedAccountId) {
        selectableSingleAccounts.firstOrNull { it.id == selectedAccountId }
            ?: selectableSingleAccounts.firstOrNull()
    }
    val category = filtered.getOrNull(categoryIndex.coerceIn(0, (filtered.size - 1).coerceAtLeast(0)))
    val toAccount = remember(transferToAccounts, selectedToAccountId) {
        transferToAccounts.firstOrNull { it.id == selectedToAccountId }
    }
    val paise = parsePaise(amount) ?: 0L
    val canShowSettlementLinkCard = initial?.isLoanRepayment != true &&
        (isEditExisting || isDraftReview || isSettlementLinked)
    val baseOwedEntries = remember(owedEntries, linkedSettlement, canShowSettlementLinkCard) {
        if (!canShowSettlementLinkCard) emptyList()
        else if (linkedSettlement != null) owedEntries.filterNot { it.id == linkedSettlement.id }
        else owedEntries
    }
    val matchingPeople = remember(canShowSettlementLinkCard, transactionType, paise, description, people, baseOwedEntries) {
        if (!canShowSettlementLinkCard) {
            emptyList()
        } else {
            SettlementTransactionMatcher.findMatchingPeopleForTransaction(
                transactionType = transactionType,
                amountPaise = paise,
                description = description,
                people = people,
                owedEntries = baseOwedEntries,
            )
        }
    }
    val strongPersonMatch = remember(matchingPeople) {
        matchingPeople.firstOrNull { it.isBestMatch }
    }
    LaunchedEffect(draftId, strongPersonMatch?.person?.id, hasExplicitInitialLinkChoice) {
        if (isDraftReview && !hasExplicitInitialLinkChoice && !unlinkedInSession &&
            stagedLinkPersonId == null && strongPersonMatch?.isHighConfidence == true
        ) {
            stageSettlementLink(strongPersonMatch.person.id)
        }
    }
    val activeLinkedSummary = remember(canShowSettlementLinkCard, activeLinkedPerson, baseOwedEntries) {
        if (!canShowSettlementLinkCard) null
        else activeLinkedPerson?.let { person ->
            PersonalLedgerCalculator.forDisplay(baseOwedEntries)
                .firstOrNull { it.normalizedName == person.normalizedName }
        }
    }
    val equalShares = remember(shared, isIncome, isTransfer, paise, selectedParticipants) {
        if (!shared || isIncome || isTransfer) emptyMap()
        else SharedExpenseHelper.calculateEqualSplit(paise, selectedParticipants.toList())
    }
    val parsedCustomShares = if (shared && !isIncome && !isTransfer && splitMethod == SplitMethod.CUSTOM) {
        selectedParticipants.associateWith { parsePaise(customShares[it].orEmpty()) }
    } else {
        emptyMap()
    }
    var customSum: Long? = 0L
    if (parsedCustomShares.isNotEmpty()) {
        for (share in parsedCustomShares.values) {
            val subtotal = customSum
            customSum = if (share == null || subtotal == null || share < 0L || share > Long.MAX_VALUE - subtotal) {
                null
            } else {
                subtotal + share
            }
        }
    }
    val isSplitValid = !shared || (
        selectedParticipants.size >= 2 && (
            splitMethod == SplitMethod.EQUAL || (splitMethod == SplitMethod.CUSTOM && customSum == paise)
        )
    )

    val canSave = if (isRoundOffTx) {
        paise > 0L
    } else if (isTransfer) {
        paise > 0 &&
            fromAccount != null &&
            toAccount != null &&
            fromAccount.id != toAccount.id &&
            SliceAccountPolicy.canReceiveTransaction(
                target = toAccount,
                type = TransactionType.TRANSFER,
                sourceAccount = fromAccount,
            ) &&
            (!isRecurring || !hasEndDate || endDateEpochDay >= dateEpochDay)
    } else {
        val isSystemInterestEdit = isEditExisting && isIncome &&
            SavingsInterestCalculator.isAutomatedInterestDescription(description)
        val targetValid = account != null && (
            if (isIncome) {
                SliceAccountPolicy.canReceiveTransaction(
                    target = account,
                    type = TransactionType.INCOME,
                    isSystemInterest = isSystemInterestEdit,
                )
            } else {
                !account.isSliceAtom || (isEditExisting && account.id == initial.accountId)
            }
        )
        paise > 0 && targetValid && category != null && isSplitValid && (!isRecurring || !hasEndDate || endDateEpochDay >= dateEpochDay)
    }

    var isSubmitting by remember(initial?.id, draftId) { mutableStateOf(false) }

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
            onBack = onCancel,
            enforceMinTouchTargets = true,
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
                            .defaultMinSize(minHeight = 48.dp)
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
            enabled = !isAmountOrTypeOrAccountLocked,
            height = connectedGroupHeight,
            textStyle = connectedGroupTextStyle,
            contentPadding = connectedGroupPadding,
            onSelect = { selectedType ->
                if (isAmountOrTypeOrAccountLocked) {
                    haptics.reject()
                    return@ExpressiveConnectedButtonGroup
                }
                if (isSettlementLinked && selectedType != transactionType) {
                    haptics.reject()
                    typeBlockedWarning = true
                    return@ExpressiveConnectedButtonGroup
                }
                typeBlockedWarning = false
                transactionType = selectedType
                if (selectedType == TransactionType.TRANSFER) {
                    if (selectedFromAccountId == null && transferFromAccounts.isNotEmpty() && initial?.type != TransactionType.TRANSFER) {
                        selectedFromAccountId = (account ?: transferFromAccounts.firstOrNull())?.id
                    }
                    val nextFrom = transferFromAccounts.firstOrNull { it.id == selectedFromAccountId }
                    val nextEligibleTo = SliceAccountPolicy.filterTransferDestinationAccounts(accounts, nextFrom)
                    if (selectedToAccountId == null && nextEligibleTo.isNotEmpty() && initial?.type != TransactionType.TRANSFER) {
                        selectedToAccountId = (nextEligibleTo.firstOrNull { it.id != nextFrom?.id } ?: nextEligibleTo.firstOrNull())?.id
                    } else if (selectedToAccountId != null && nextEligibleTo.none { it.id == selectedToAccountId }) {
                        selectedToAccountId = null
                    }
                } else {
                    categoryIndex = 0
                    val nextSingle = if (selectedType == TransactionType.INCOME) {
                        val allowInterestId = if (isEditExisting && initial.description.let { SavingsInterestCalculator.isAutomatedInterestDescription(it) }) {
                            initial.accountId
                        } else null
                        SliceAccountPolicy.filterIncomeAccounts(accounts, allowExistingInterestAccountId = allowInterestId)
                    } else {
                        SliceAccountPolicy.filterExpenseAccounts(accounts, allowExistingAccountId = if (isEditExisting) initial.accountId else null)
                    }
                    if (selectedAccountId == null || nextSingle.none { it.id == selectedAccountId }) {
                        selectedAccountId = nextSingle.getOrNull(
                            DefaultAccountPreferences.resolveAccountIndex(nextSingle, initial?.accountId, defaultAccountId)
                        )?.id
                    }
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
        AnimatedVisibility(
            visible = typeBlockedWarning && isSettlementLinked,
            enter = SpendTrackMotion.expandEnter(reducedMotion),
            exit = SpendTrackMotion.expandExit(reducedMotion),
        ) {
            Text(
                text = "Unlink the Personal Ledger settlement below before changing transaction type.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        OutlinedTextField(
            value = amount,
            onValueChange = { if (!isAmountOrTypeOrAccountLocked) amount = it },
            modifier = Modifier.fillMaxWidth(),
            enabled = !isAmountOrTypeOrAccountLocked,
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
                fromAccount?.name ?: if (transferFromAccounts.isEmpty()) "No account" else "Select source account",
                fromAccountNames,
                fromAccountNames.isNotEmpty(),
                fromMenuExpanded,
                { fromMenuExpanded = it }
            ) { idx ->
                val picked = transferFromAccounts.getOrNull(idx) ?: return@SelectionMenu
                selectedFromAccountId = picked.id
                val nextEligibleTo = SliceAccountPolicy.filterTransferDestinationAccounts(accounts, picked)
                if (selectedToAccountId != null && nextEligibleTo.none { it.id == selectedToAccountId }) {
                    selectedToAccountId = null
                }
            }
            SelectionMenu(
                "To account",
                toAccount?.name ?: if (transferToAccounts.isEmpty()) "No account" else "Select destination account",
                toAccountNames,
                toAccountNames.isNotEmpty(),
                toMenuExpanded,
                { toMenuExpanded = it }
            ) { idx ->
                selectedToAccountId = transferToAccounts.getOrNull(idx)?.id
            }
            if (fromAccount != null && toAccount != null && fromAccount.id == toAccount.id) {
                Text("Source and destination must be different accounts.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (fromAccount != null && toAccount != null &&
                !SliceAccountPolicy.canReceiveTransaction(toAccount, TransactionType.TRANSFER, fromAccount)
            ) {
                Text(
                    "Slice Atom pockets can only receive transfers from your main Slice savings account.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        } else if (isRoundOffTx) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f))
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Non-cash Settlement Round-off",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Text(
                        text = "Category: Net Settlement Round-off · Does not affect any Bank, UPI, or Cash wallet balance. Amount, type, category, and account are locked; only description and date can be edited.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f)
                    )
                }
            }
        } else {
            // Standard Income/Expense fields (Account first, then Category)
            if (isGroupedSettlementCashTx) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f))
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Paired Round-off Settlement",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "Amount, type, and account are locked because this entry is paired with a settlement round-off. Delete and re-create the grouped settlement entries to change the amount or account.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f)
                        )
                    }
                }
            }
            SelectionMenu(
                if (isIncome) "Credit to" else "Account",
                account?.name ?: "No eligible account",
                singleAccountNames,
                !isGroupedSettlementCashTx && singleAccountNames.isNotEmpty(),
                accountMenuExpanded,
                { accountMenuExpanded = it }
            ) { idx ->
                if (!isGroupedSettlementCashTx) {
                    selectedAccountId = selectableSingleAccounts.getOrNull(idx)?.id
                }
            }
            SelectionMenu(
                "Category",
                category?.name ?: "No matching category",
                categoryNames,
                categoryNames.isNotEmpty(),
                categoryMenuExpanded,
                { categoryMenuExpanded = it }
            ) { categoryIndex = it }
            if (initial?.isLoanRepayment != true && (isEditExisting || isDraftReview || isSettlementLinked)) {
                if (isDraftReview && (strongPersonMatch != null || isSettlementLinked)) {
                    val chipPerson = activeLinkedPerson ?: strongPersonMatch?.person
                    val chipSummary = activeLinkedSummary ?: strongPersonMatch?.summary
                    if (chipPerson != null) {
                        if (chipSummary != null) {
                            val dirLabel = if (chipSummary.netDirection == OwedDirection.OWED_TO_ME) "owes you" else "you owe"
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                            ) {
                                Text(
                                    text = "Matches Personal Ledger: ${chipSummary.displayName} $dirLabel ${formatTxAmountDisplay(chipSummary.netAmountPaise, amountsHidden)}",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                        FilterChip(
                            selected = isSettlementLinked,
                            onClick = {
                                haptics.selection()
                                if (isSettlementLinked) {
                                    clearSettlementLink()
                                } else {
                                    stageSettlementLink(chipPerson.id)
                                }
                            },
                            leadingIcon = if (isSettlementLinked) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else {
                                { Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            },
                            label = { Text("Link as Settlement on Approve") }
                        )
                    }
                }
                PersonalLedgerSettlementCard(
                    isIncome = isIncome,
                    paise = paise,
                    amountsHidden = amountsHidden,
                    linkedPerson = activeLinkedPerson,
                    linkedSummary = activeLinkedSummary,
                    linkedAllocatedPaise = if (hasActiveDbLink && stagedLinkPersonId == null && !unlinkedInSession) {
                        linkedSettlementAllocations.sumOf { it.appliedPaise }
                    } else 0L,
                    strongMatch = strongPersonMatch,
                    allowMutation = !isGroupedSettlementCashTx,
                    onApplyMatch = { personId ->
                        haptics.confirm()
                        stageSettlementLink(personId)
                    },
                    onOpenPicker = {
                        haptics.click()
                        showLinkPersonSheet = true
                    },
                    onUnlink = {
                        haptics.selection()
                        clearSettlementLink(initial?.id ?: 0L)
                    }
                )
            }
            if (!isIncome && !isRoundOffTx && !isGroupedSettlementCashTx) {
                Column(Modifier.fillMaxWidth().animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .toggleable(
                                value = shared,
                                role = Role.Checkbox,
                                onValueChange = { next ->
                                    haptics.selection()
                                    shared = next
                                },
                            )
                            .padding(vertical = 4.dp)
                    ) {
                        Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            Checkbox(checked = shared, onCheckedChange = null)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("Is Shared?", style = MaterialTheme.typography.bodyLarge)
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
                                        newParticipantName = ""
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
                                height = connectedGroupHeight,
                                textStyle = connectedGroupTextStyle,
                                contentPadding = connectedGroupPadding,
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
                                                Text(
                                                    formatTxAmountDisplay(equalShares[person] ?: 0L, amountsHidden),
                                                    style = MaterialTheme.typography.bodyMedium.tabular(),
                                                    fontWeight = FontWeight.SemiBold,
                                                )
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
                                        val allocatedText = customSum?.let { formatTxAmountDisplay(it, amountsHidden) } ?: "Invalid amount"
                                        val totalText = formatTxAmountDisplay(paise, amountsHidden)
                                        Text(
                                            "$allocatedText of $totalText",
                                            style = MaterialTheme.typography.bodySmall.tabular(),
                                            color = if (customSum == paise) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                        )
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

        if (!isRoundOffTx) {
            ExcludeFromCalculationsSection(
                checked = isExcludedFromCalculations,
                isSettlementLinked = isSettlementLinked,
                isIncome = isIncome,
                onToggle = { isExcludedFromCalculations = it }
            )
        }

        if (canMakeRecurring && !isRoundOffTx) {
            TransactionToggleCard(
                title = "Is Recurring?",
                description = if (isSettlementLinked) {
                    "Disabled while linked to a settlement"
                } else {
                    "Automatically creates transactions on schedule"
                },
                checked = isRecurring && !isSettlementLinked,
                enabled = !isSettlementLinked,
                onCheckedChange = {
                    if (!isSettlementLinked) {
                        haptics.selection()
                        isRecurring = it
                    }
                }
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .toggleable(
                                    value = hasEndDate,
                                    role = Role.Switch,
                                    onValueChange = {
                                        haptics.selection()
                                        hasEndDate = it
                                    },
                                ),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Set End Date", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = hasEndDate, onCheckedChange = null)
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
        Button(
            onClick = {
                if (isSubmitting) return@Button

                val resolvedRecordAsIncome = when {
                    !isIncome -> true
                    isSettlementLinked -> false
                    else -> category?.recordAsIncome ?: initial?.recordAsIncome ?: true
                }

                val finalSplitDetails = if (shared && !isIncome && !isTransfer) {
                    val sharesPaise = if (splitMethod == SplitMethod.EQUAL) {
                        equalShares
                    } else {
                        parsedCustomShares.mapValues { (_, share) -> requireNotNull(share) }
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
                        (parsedCustomShares["You"] ?: parsedCustomShares["Me"]) ?: 0L
                    }
                } else null

                fun buildTransferTx(fromId: Long, toId: Long?, keepInBalance: Boolean): TransactionEntity =
                    (initial ?: TransactionEntity(
                        dateEpochDay = dateEpochDay,
                        description = description.trim(),
                        amountPaise = paise,
                        categoryId = 0L,
                        accountId = fromId,
                    )).copy(
                        id = initial?.id ?: 0L,
                        dateEpochDay = dateEpochDay,
                        description = description.trim(),
                        amountPaise = paise,
                        categoryId = 0L,
                        accountId = fromId,
                        type = TransactionType.TRANSFER,
                        isShared = false,
                        mySharePaise = null,
                        sharedWith = "",
                        destinationAccountId = toId,
                        isExcludedFromCalculations = isExcludedFromCalculations,
                        originalExpenseId = null,
                        isLoanRepayment = false,
                        splitDetails = "",
                        recordAsIncome = true,
                        keepInAccountBalance = keepInBalance,
                    )

                fun buildStandardTx(
                    accId: Long,
                    catId: Long,
                    savedAmount: Long,
                    savedType: TransactionType,
                ): TransactionEntity =
                    (initial ?: TransactionEntity(
                        dateEpochDay = dateEpochDay,
                        description = description.trim(),
                        amountPaise = savedAmount,
                        categoryId = catId,
                        accountId = accId,
                    )).copy(
                        id = initial?.id ?: 0L,
                        dateEpochDay = dateEpochDay,
                        description = description.trim(),
                        amountPaise = savedAmount,
                        categoryId = catId,
                        accountId = accId,
                        type = savedType,
                        isShared = shared && !isIncome,
                        mySharePaise = myShareFinal,
                        sharedWith = finalSharedWith,
                        destinationAccountId = null,
                        isExcludedFromCalculations = isExcludedFromCalculations,
                        originalExpenseId = initial?.originalExpenseId,
                        isLoanRepayment = initial?.isLoanRepayment ?: false,
                        splitDetails = finalSplitDetails,
                        recordAsIncome = resolvedRecordAsIncome,
                        keepInAccountBalance = initial?.keepInAccountBalance ?: false,
                        settlementGroupId = initial?.settlementGroupId,
                        isSettlementRoundoff = initial?.isSettlementRoundoff ?: false,
                        affectsWalletBalance = initial?.affectsWalletBalance ?: true,
                        originalPendingPaise = initial?.originalPendingPaise,
                        actualSettledPaise = initial?.actualSettledPaise,
                    )

                if (isRecurring && canMakeRecurring) {
                    val recurringAccountId = if (isTransfer) {
                        fromAccount?.id ?: initial?.accountId
                    } else {
                        account?.id ?: initial?.accountId
                    } ?: return@Button
                    val recurringCategoryId = if (isTransfer) {
                        0L
                    } else {
                        category?.id ?: initial?.categoryId ?: return@Button
                    }
                    val recurringDestinationAccountId = if (isTransfer) {
                        toAccount?.id ?: initial?.destinationAccountId ?: return@Button
                    } else {
                        null
                    }
                    val recurring = RecurringTransactionEntity(
                        description = description.trim(),
                        amountPaise = paise,
                        categoryId = recurringCategoryId,
                        accountId = recurringAccountId,
                        type = transactionType,
                        frequency = frequency,
                        startDateEpochDay = dateEpochDay,
                        endDateEpochDay = if (hasEndDate) endDateEpochDay else null,
                        nextOccurrenceEpochDay = dateEpochDay,
                        isEnabled = true,
                        isShared = shared && !isIncome && !isTransfer,
                        mySharePaise = myShareFinal,
                        sharedWith = finalSharedWith,
                        destinationAccountId = recurringDestinationAccountId,
                    )
                    isSubmitting = true
                    haptics.confirm()
                    if (isEditExisting) {
                        val editedTx = if (isTransfer) {
                            val fromId = fromAccount?.id ?: initial.accountId
                            val toId = toAccount?.id ?: initial.destinationAccountId
                            buildTransferTx(fromId, toId, keepInBalance = initial.keepInAccountBalance)
                        } else {
                            val accId = account?.id ?: initial.accountId
                            val catId = category?.id ?: initial.categoryId
                            val savedType = if (isIncome) TransactionType.INCOME else TransactionType.EXPENSE
                            buildStandardTx(accId, catId, paise, savedType)
                        }
                        onSaveEditWithRecurring?.invoke(editedTx, recurring)
                    } else {
                        onSaveRecurring?.invoke(recurring)
                    }
                } else if (isTransfer) {
                    val fromId = fromAccount?.id ?: initial?.accountId ?: 0L
                    val toId = toAccount?.id ?: initial?.destinationAccountId
                    isSubmitting = true
                    haptics.confirm()
                    onSaved(buildTransferTx(fromId, toId, keepInBalance = initial?.keepInAccountBalance ?: false))
                } else if (isRoundOffTx) {
                    val previous = initial
                    isSubmitting = true
                    haptics.confirm()
                    onSaved(
                        SettlementRoundOffPolicy.applyRoundOffEditRestrictions(
                            previous = previous,
                            editedDescription = description,
                            editedDateEpochDay = dateEpochDay,
                        )
                    )
                } else {
                    val accId = if (isGroupedSettlementCashTx) initial.accountId else (account?.id ?: initial?.accountId ?: 0L)
                    val catId = category?.id ?: initial?.categoryId ?: 0L
                    val savedAmount = if (isGroupedSettlementCashTx) initial.amountPaise else paise
                    val savedType = if (isGroupedSettlementCashTx) initial.type else if (isIncome) TransactionType.INCOME else TransactionType.EXPENSE
                    val txToSave = buildStandardTx(accId, catId, savedAmount, savedType)
                    isSubmitting = true
                    haptics.confirm()
                    if (onSavedWithSettlementLink != null) {
                        onSavedWithSettlementLink(txToSave, activeLinkedPersonId)
                    } else {
                        onSaved(txToSave)
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 54.dp)
                .pressScale(saveInteraction),
            enabled = canSave && !isSubmitting,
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
    if (showLinkPersonSheet && !isTransfer) {
        LinkPersonBottomSheet(
            isIncome = isIncome,
            txAmountPaise = paise,
            amountsHidden = amountsHidden,
            candidates = matchingPeople,
            onSelect = { personId ->
                stageSettlementLink(personId)
                showLinkPersonSheet = false
            },
            onDismiss = { showLinkPersonSheet = false }
        )
    }
}

internal fun formatTxAmountDisplay(paise: Long, amountsHidden: Boolean): String =
    if (amountsHidden) "₹••••" else money(paise)

@Composable
private fun TransactionToggleCard(
    title: String,
    description: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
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
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .toggleable(
                        value = checked,
                        enabled = enabled,
                        role = Role.Switch,
                        onValueChange = onCheckedChange,
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!description.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Switch(checked = checked, onCheckedChange = null, enabled = enabled)
            }
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PersonalLedgerSettlementCard(
    isIncome: Boolean,
    paise: Long,
    amountsHidden: Boolean,
    linkedPerson: PersonEntity?,
    linkedSummary: PersonLedgerSummary?,
    linkedAllocatedPaise: Long = 0L,
    strongMatch: EligibleSettlementPerson?,
    allowMutation: Boolean = true,
    onApplyMatch: (Long) -> Unit,
    onOpenPicker: () -> Unit,
    onUnlink: () -> Unit,
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val isLinked = linkedPerson != null
    val cardContainerColor = if (isLinked) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val cardTitleColor = if (isLinked) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = cardContainerColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Personal Ledger Settlement",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = cardTitleColor
            )
            if (linkedPerson == null) {
                Text(
                    text = "Not linked to any ledger person",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (allowMutation) {
                    if (strongMatch != null) {
                        val directionText = if (strongMatch.summary.netDirection == OwedDirection.OWED_TO_ME) {
                            "Owes you"
                        } else {
                            "You owe"
                        }
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Suggested match: ${strongMatch.summary.displayName} · $directionText ${formatTxAmountDisplay(strongMatch.summary.netAmountPaise, amountsHidden)}",
                                    style = MaterialTheme.typography.labelMedium.tabular(),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                FilledTonalButton(
                                    onClick = { onApplyMatch(strongMatch.person.id) },
                                    shapes = ButtonDefaults.shapes(),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                ) {
                                    Text("Link")
                                }
                            }
                        }
                    }
                    FilledTonalButton(
                        onClick = onOpenPicker,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Choose person...")
                    }
                }
            } else {
                val owedBeforeThisTx = (linkedSummary?.netAmountPaise ?: 0L) + linkedAllocatedPaise
                val remaining = owedBeforeThisTx - paise
                val isOverSettled = paise > 0L && owedBeforeThisTx > 0L && remaining < 0L
                val txAmtText = formatTxAmountDisplay(paise, amountsHidden)
                val owedText = formatTxAmountDisplay(owedBeforeThisTx, amountsHidden)
                val statusText = when {
                    owedBeforeThisTx <= 0L -> "Linked ($txAmtText)"
                    remaining == 0L -> "Settles $txAmtText of $owedText (Paid in full)"
                    remaining > 0L -> "Settles $txAmtText of $owedText (${formatTxAmountDisplay(remaining, amountsHidden)} remaining)"
                    else -> "Settles $txAmtText of $owedText (Exceeds by ${formatTxAmountDisplay(-remaining, amountsHidden)})"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Linked to ${linkedPerson.name}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                    if (allowMutation) {
                        FilledTonalButton(
                            onClick = onUnlink,
                            shape = RoundedCornerShape(100),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Text("Unlink")
                        }
                    }
                }
                if (isOverSettled) {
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
                                text = "Warning: $txAmtText exceeds ${linkedPerson.name}'s current owed balance of $owedText.",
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LinkPersonBottomSheet(
    isIncome: Boolean,
    txAmountPaise: Long,
    amountsHidden: Boolean,
    candidates: List<EligibleSettlementPerson>,
    onSelect: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraExtraLarge
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Link to Person",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isIncome) "Open people who owe you" else "Open people you owe",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = {
                        haptics.click()
                        onDismiss()
                    },
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            if (candidates.isEmpty()) {
                ExpressiveEmptyStateCard(
                    title = "No matching open balances",
                    message = if (isIncome) {
                        "No one currently owes you money in Personal Ledger."
                    } else {
                        "You currently don't owe anyone in Personal Ledger."
                    },
                    icon = Icons.Outlined.Link
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(candidates, key = { it.person.id }) { candidate ->
                        val currentBalance = candidate.summary.netAmountPaise
                        val remaining = currentBalance - txAmountPaise
                        val previewText = when {
                            txAmountPaise <= 0L -> null
                            remaining == 0L -> "Full settlement · Remaining: ${if (amountsHidden) "₹••••" else "₹0.00"}"
                            remaining > 0L -> "Partial settlement · Remaining: ${formatTxAmountDisplay(remaining, amountsHidden)}"
                            else -> "Over-settlement warning · Exceeds by ${formatTxAmountDisplay(-remaining, amountsHidden)}"
                        }
                        val isOver = txAmountPaise > currentBalance && txAmountPaise > 0L
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    haptics.selection()
                                    onSelect(candidate.person.id)
                                },
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = candidate.summary.displayName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (candidate.isBestMatch) {
                                            Surface(
                                                shape = RoundedCornerShape(100),
                                                color = MaterialTheme.colorScheme.primaryContainer
                                            ) {
                                                Text(
                                                    text = "Best Match",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = formatTxAmountDisplay(currentBalance, amountsHidden),
                                        style = MaterialTheme.typography.titleMedium.tabular(),
                                        fontWeight = FontWeight.Bold,
                                        color = if (isIncome) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                    )
                                }
                                if (previewText != null) {
                                    Text(
                                        text = previewText,
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                        color = if (isOver) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionMenu(
    label: String,
    value: String,
    options: List<String>,
    enabled: Boolean,
    expanded: Boolean,
    setExpanded: (Boolean) -> Unit,
    select: (Int) -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    Box(Modifier.fillMaxWidth()) {
        ExpressiveSelectionField(
            label = label,
            value = value,
            expanded = expanded,
            onClick = { if (enabled) setExpanded(true) },
            modifier = Modifier.alpha(if (enabled) 1f else 0.6f)
        )
        DropdownMenu(expanded, { setExpanded(false) }) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(text = { Text(option) }, onClick = { haptics.selection(); select(index); setExpanded(false) })
            }
        }
    }
}

@Composable
private fun ExcludeFromCalculationsSection(
    checked: Boolean,
    isSettlementLinked: Boolean,
    isIncome: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .toggleable(
                    value = checked,
                    role = Role.Checkbox,
                    onValueChange = { next ->
                        haptics.selection()
                        onToggle(next)
                    },
                )
                .padding(vertical = 4.dp)
        ) {
            Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = null
                )
            }
            Spacer(Modifier.width(8.dp))
            Text("Is Excluded?", style = MaterialTheme.typography.bodyLarge)
        }
        if (isSettlementLinked && checked) {
            Text(
                text = if (isIncome) {
                    "Auto-enabled for linked settlements so Income isn't inflated"
                } else {
                    "Auto-enabled for linked settlements so Spending isn't inflated"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 48.dp)
            )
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
): Int {
    val selectable = filterSelectableCategories(categories, isIncome, initialCategoryId)
    val directIdx = selectable.indexOfFirst { it.id == initialCategoryId }
    if (directIdx >= 0) return directIdx
    val rawName = initialCategoryId?.let { id -> categories.firstOrNull { it.id == id }?.name }
    if (!rawName.isNullOrBlank()) {
        val sameNameIdx = selectable.indexOfFirst { it.name.equals(rawName, ignoreCase = true) }
        if (sameNameIdx >= 0) return sameNameIdx
    }
    return 0
}
