package com.spendtrack.app.importer.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Context
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.theme.SpendTrackThemeTokens
import com.spendtrack.app.ui.components.ExpressiveConnectedButtonGroup
import com.spendtrack.app.ui.components.ExpressiveDateButton
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.components.ExpressiveSelectionField
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.domain.parsePaise
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.SliceAccountPolicy
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.importer.detector.StatementFormat
import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImportBatch
import com.spendtrack.app.importer.model.ImportStatus
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import com.spendtrack.app.importer.model.ReviewStatus
import com.spendtrack.app.importer.model.StatementFileEntry
import com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK
import com.spendtrack.app.domain.formatIndianMoney
import com.spendtrack.app.domain.formatMaskedMoney
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ImportScreen(
    viewModel: ImportViewModel,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    existingTransactions: List<TransactionEntity>,
    selectedUris: List<Uri>,
    onSelectedUrisConsumed: () -> Unit,
    onPickFiles: () -> Unit,
    onBack: () -> Unit,
    bottomContentPadding: Dp = 0.dp,
    applyTopBarInsets: Boolean = true,
    showBackButton: Boolean = true,
    onSettings: (() -> Unit)? = null,
    onActiveFlowChange: (Boolean) -> Unit = {},
    amountsHiddenOverride: Boolean? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val observedHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val amountsHidden = amountsHiddenOverride ?: observedHidden

    val isActiveFlow = state !is ImportState.Idle
    LaunchedEffect(isActiveFlow) {
        onActiveFlowChange(isActiveFlow)
    }
    DisposableEffect(Unit) {
        onDispose { onActiveFlowChange(false) }
    }

    LaunchedEffect(selectedUris) {
        if (selectedUris.isNotEmpty()) viewModel.selectFiles(context, selectedUris, accounts)
        if (selectedUris.isNotEmpty()) onSelectedUrisConsumed()
    }

    var transactionToEdit by remember { mutableStateOf<NormalizedTransaction?>(null) }

    Scaffold(
        contentWindowInsets = if (applyTopBarInsets) ScaffoldDefaults.contentWindowInsets else WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                windowInsets = if (applyTopBarInsets) TopAppBarDefaults.windowInsets else WindowInsets(0, 0, 0, 0),
                title = {
                    Text(
                        when (state) {
                            is ImportState.Review -> "Review Statement Import"
                            is ImportState.AccountMapping -> "Map Statement Accounts"
                            is ImportState.Success -> "Import Summary"
                            else -> "Import Statement"
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    if (showBackButton || state is ImportState.Review || state is ImportState.AccountMapping) {
                        val backInteraction = remember { MutableInteractionSource() }
                        FilledTonalIconButton(
                            onClick = {
                                if (state is ImportState.Review || state is ImportState.AccountMapping) {
                                    viewModel.cancelImport()
                                } else {
                                    onBack()
                                }
                            },
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                            interactionSource = backInteraction,
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .size(44.dp)
                                .pressScale(backInteraction, SpendTrackMotion.ScaleIcon)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", modifier = Modifier.size(20.dp))
                        }
                    }
                },
                actions = {
                    if (onSettings != null && state is ImportState.Idle) {
                        val settingsInteraction = remember { MutableInteractionSource() }
                        FilledTonalIconButton(
                            onClick = onSettings,
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            interactionSource = settingsInteraction,
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .size(44.dp)
                                .pressScale(settingsInteraction, SpendTrackMotion.ScaleIcon)
                        ) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            val reducedMotion = rememberReducedMotionEnabled()
            AnimatedContent(
                targetState = state,
                contentKey = { it::class },
                transitionSpec = {
                    if (reducedMotion) {
                        SpendTrackMotion.reducedFadeTransition()
                    } else {
                        fadeIn(tween(SpendTrackMotion.DurationSubscreen, easing = SpendTrackMotion.EaseOut)) togetherWith
                            fadeOut(tween(SpendTrackMotion.DurationSubscreenExit, easing = SpendTrackMotion.EaseOut))
                    }
                },
                label = "ImportStageTransition"
            ) { s ->
                when (s) {
                is ImportState.Idle -> {
                    IdleStage(
                        onSelectFiles = onPickFiles,
                        bottomContentPadding = bottomContentPadding,
                    )
                }

                is ImportState.Analyzing -> {
                    LoadingStage(message = s.message)
                }

                is ImportState.AccountMapping -> {
                    AccountMappingStage(
                        files = s.files,
                        mappings = s.mappings,
                        accounts = accounts,
                        onUpdateMapping = { filename, accountId ->
                            viewModel.updateAccountMapping(filename, accountId)
                        },
                        onProceed = {
                            viewModel.confirmAccountMapping(context, categories, existingTransactions, accounts)
                        },
                        onCancel = { viewModel.cancelImport() }
                    )
                }

                is ImportState.Review -> {
                    ReviewStage(
                        batch = s.batch,
                        currentFilter = s.currentFilter,
                        accounts = accounts,
                        categories = categories,
                        amountsHidden = amountsHidden,
                        onFilterSelected = viewModel::setReviewFilter,
                        onAccept = viewModel::acceptTransaction,
                        onRemove = viewModel::removeTransaction,
                        onUndo = viewModel::undoStatus,
                        onEdit = { tx -> transactionToEdit = tx },
                        onAcceptAllHighConfidence = viewModel::acceptAllHighConfidence,
                        onRemoveAllDuplicates = viewModel::removeAllDuplicates,
                        onDiscard = { viewModel.cancelImport() },
                        onConfirmImport = { viewModel.confirmImport(context) }
                    )
                }

                is ImportState.Importing -> {
                    LoadingStage(message = "Committing accepted transactions to database...")
                }

                is ImportState.Success -> {
                    SuccessStage(
                        successState = s,
                        onDone = {
                            viewModel.reset()
                            onBack()
                        }
                    )
                }

                is ImportState.Error -> {
                    ErrorStage(
                        message = s.message,
                        onDismiss = { viewModel.reset() }
                    )
                }
                }
            }

            // Edit Transaction Dialog
            transactionToEdit?.let { tx ->
                EditTransactionDialog(
                    transaction = tx,
                    accounts = accounts,
                    categories = categories,
                    onDismiss = { transactionToEdit = null },
                    onSave = { merchant, amountPaise, dateEpochDay, type, catId, srcAccId, dstAccId, isExcluded ->
                        viewModel.editTransaction(
                            txId = tx.id,
                            merchant = merchant,
                            amountPaise = amountPaise,
                            dateEpochDay = dateEpochDay,
                            type = type,
                            categoryId = catId,
                            sourceAccountId = srcAccId,
                            destinationAccountId = dstAccId,
                            isExcludedFromCalculations = isExcluded
                        )
                        transactionToEdit = null
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun IdleStage(
    onSelectFiles: () -> Unit,
    bottomContentPadding: Dp = 0.dp,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 24.dp + bottomContentPadding),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = MaterialTheme.shapes.extraExtraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ExpressiveTonalIconBadge(
                    icon = Icons.Default.Description,
                    contentDescription = null,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    polygon = MaterialShapes.Cookie12Sided,
                    size = 84.dp,
                    iconSize = 38.dp
                )
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = "Import Statement",
                    style = MaterialTheme.typography.headlineSmall
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Select one or more PDF bank or credit card statements. All parsing is done 100% locally on your device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    onClick = onSelectFiles,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                ) {
                    Icon(Icons.Default.FileOpen, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Select PDF Statements")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoadingStage(message: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = MaterialTheme.shapes.extraExtraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 36.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ContainedLoadingIndicator(modifier = Modifier.size(64.dp))
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AccountMappingStage(
    files: List<StatementFileEntry>,
    mappings: Map<String, Long>,
    accounts: List<AccountEntity>,
    onUpdateMapping: (String, Long) -> Unit,
    onProceed: () -> Unit,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Text(
                text = "Select Target Account",
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Choose which SpendWise account to import transactions into for each statement file.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(files, key = { it.fileKey }) { file ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.extraLarge,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Text(
                                text = file.filename,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Surface(
                                shape = RoundedCornerShape(100),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    text = file.format.name.replace('_', ' '),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))

                            val selectedAccountId = mappings[file.fileKey] ?: 0L
                            var expanded by remember { mutableStateOf(false) }
                            val currentAccount = accounts.firstOrNull { it.id == selectedAccountId }

                            Box(modifier = Modifier.fillMaxWidth()) {
                                ExpressiveSelectionField(
                                    label = "Target Account",
                                    value = currentAccount?.name ?: "Select an account...",
                                    expanded = expanded,
                                    onClick = { expanded = true }
                                )
                                DropdownMenu(
                                    expanded = expanded,
                                    onDismissRequest = { expanded = false }
                                ) {
                                    accounts.forEach { acc ->
                                        DropdownMenuItem(
                                            text = { Text("${acc.name}${if (acc.isCreditCard) " (Credit Card)" else ""}") },
                                            onClick = {
                                                onUpdateMapping(file.fileKey, acc.id)
                                                expanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom Action Bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(Modifier.fillMaxWidth()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val cancelInteraction = remember { MutableInteractionSource() }
                    val proceedInteraction = remember { MutableInteractionSource() }
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.weight(1f).pressScale(cancelInteraction, SpendTrackMotion.ScaleButton),
                        shapes = ButtonDefaults.shapes(),
                        interactionSource = cancelInteraction,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = "Cancel",
                            textAlign = TextAlign.Center,
                            maxLines = 1
                        )
                    }
                    Button(
                        onClick = onProceed,
                        modifier = Modifier.weight(1.8f).pressScale(proceedInteraction, SpendTrackMotion.ScaleButton),
                        shapes = ButtonDefaults.shapes(),
                        interactionSource = proceedInteraction,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = "Continue to Review",
                            textAlign = TextAlign.Center,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ReviewStage(
    batch: ImportBatch,
    currentFilter: ReviewFilter,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    amountsHidden: Boolean,
    onFilterSelected: (ReviewFilter) -> Unit,
    onAccept: (String) -> Unit,
    onRemove: (String) -> Unit,
    onUndo: (String) -> Unit,
    onEdit: (NormalizedTransaction) -> Unit,
    onAcceptAllHighConfidence: () -> Unit,
    onRemoveAllDuplicates: () -> Unit,
    onDiscard: () -> Unit,
    onConfirmImport: () -> Unit
) {
    val totalCount = batch.transactions.size
    val pendingCount = batch.transactions.count { it.reviewStatus == ReviewStatus.PENDING }
    val acceptedCount = batch.transactions.count { it.isAccepted }
    val removedCount = batch.transactions.count { it.reviewStatus == ReviewStatus.REMOVED }

    val filteredTransactions = remember(batch.transactions, currentFilter) {
        when (currentFilter) {
            ReviewFilter.ALL -> batch.transactions
            ReviewFilter.PENDING -> batch.transactions.filter { it.reviewStatus == ReviewStatus.PENDING }
            ReviewFilter.ACCEPTED -> batch.transactions.filter { it.isAccepted }
            ReviewFilter.REMOVED -> batch.transactions.filter { it.reviewStatus == ReviewStatus.REMOVED }
        }
    }
    val accountMap = remember(accounts) { accounts.associateBy { it.id } }
    val categoryMap = remember(categories) { categories.associateBy { it.id } }

    Column(modifier = Modifier.fillMaxSize()) {
        // Files Summary Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Parsed Statements (${batch.files.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                batch.files.forEach { file ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = file.filename,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${file.transactionCount} txns · ${if (file.isReconciled) "Reconciled" else "Checked"}",
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = if (file.isReconciled) SpendTrackThemeTokens.semanticColors.positive else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Quick Bulk Actions Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val acceptAllInteraction = remember { MutableInteractionSource() }
            val removeDupsInteraction = remember { MutableInteractionSource() }
            FilledTonalButton(
                onClick = onAcceptAllHighConfidence,
                shapes = ButtonDefaults.shapes(),
                interactionSource = acceptAllInteraction,
                modifier = Modifier.weight(1f).pressScale(acceptAllInteraction, SpendTrackMotion.ScaleButton),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text("Accept New (${batch.transactions.count { it.status == ImportStatus.NEW && it.reviewStatus == ReviewStatus.PENDING }})", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
                onClick = onRemoveAllDuplicates,
                shapes = ButtonDefaults.shapes(),
                interactionSource = removeDupsInteraction,
                modifier = Modifier.weight(1f).pressScale(removeDupsInteraction, SpendTrackMotion.ScaleButton),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text("Remove Duplicates", style = MaterialTheme.typography.labelSmall)
            }
        }

        // Filter Chips Bar (horizontally scrollable to prevent wrapping on narrow screens)
        val filterChipColors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val allChipInt = remember { MutableInteractionSource() }
            val pendingChipInt = remember { MutableInteractionSource() }
            val acceptedChipInt = remember { MutableInteractionSource() }
            val removedChipInt = remember { MutableInteractionSource() }
            FilterChip(
                selected = currentFilter == ReviewFilter.ALL,
                onClick = { onFilterSelected(ReviewFilter.ALL) },
                interactionSource = allChipInt,
                shape = CircleShape,
                colors = filterChipColors,
                modifier = Modifier.pressScale(allChipInt, SpendTrackMotion.ScaleButton),
                label = { Text("All ($totalCount)", maxLines = 1) }
            )
            FilterChip(
                selected = currentFilter == ReviewFilter.PENDING,
                onClick = { onFilterSelected(ReviewFilter.PENDING) },
                interactionSource = pendingChipInt,
                shape = CircleShape,
                colors = filterChipColors,
                modifier = Modifier.pressScale(pendingChipInt, SpendTrackMotion.ScaleButton),
                label = { Text("Pending ($pendingCount)", maxLines = 1) }
            )
            FilterChip(
                selected = currentFilter == ReviewFilter.ACCEPTED,
                onClick = { onFilterSelected(ReviewFilter.ACCEPTED) },
                interactionSource = acceptedChipInt,
                shape = CircleShape,
                colors = filterChipColors,
                modifier = Modifier.pressScale(acceptedChipInt, SpendTrackMotion.ScaleButton),
                label = { Text("Accepted ($acceptedCount)", maxLines = 1) }
            )
            FilterChip(
                selected = currentFilter == ReviewFilter.REMOVED,
                onClick = { onFilterSelected(ReviewFilter.REMOVED) },
                interactionSource = removedChipInt,
                shape = CircleShape,
                colors = filterChipColors,
                modifier = Modifier.pressScale(removedChipInt, SpendTrackMotion.ScaleButton),
                label = { Text("Removed ($removedCount)", maxLines = 1) }
            )
        }

        // Transactions List
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (filteredTransactions.isEmpty()) {
                item {
                    ExpressiveEmptyStateCard(
                        title = "No transactions here",
                        message = "Switch the review filter above to inspect other parsed entries.",
                        icon = Icons.Default.Description,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
            } else {
                items(filteredTransactions, key = { it.id }) { tx ->
                    val accountName = accountMap[tx.sourceAccountId]?.name ?: "Account"
                    val categoryName = categoryMap[tx.categoryId]?.name ?: "Uncategorized"

                    TransactionReviewCard(
                        transaction = tx,
                        accountName = accountName,
                        categoryName = categoryName,
                        amountsHidden = amountsHidden,
                        onAccept = { onAccept(tx.id) },
                        onRemove = { onRemove(tx.id) },
                        onUndo = { onUndo(tx.id) },
                        onEdit = { onEdit(tx) }
                    )
                }
            }
        }

        // Bottom Action Bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(Modifier.fillMaxWidth()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val discardInt = remember { MutableInteractionSource() }
                    val confirmInt = remember { MutableInteractionSource() }
                    OutlinedButton(
                        onClick = onDiscard,
                        shapes = ButtonDefaults.shapes(),
                        interactionSource = discardInt,
                        modifier = Modifier.pressScale(discardInt, SpendTrackMotion.ScaleButton)
                    ) {
                        Text("Discard")
                    }

                    Button(
                        onClick = onConfirmImport,
                        enabled = acceptedCount > 0,
                        shapes = ButtonDefaults.shapes(),
                        interactionSource = confirmInt,
                        modifier = Modifier.pressScale(confirmInt, SpendTrackMotion.ScaleButton)
                    ) {
                        Icon(Icons.Default.CloudUpload, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Import $acceptedCount ${if (acceptedCount == 1) "Txn" else "Txns"}")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TransactionReviewCard(
    transaction: NormalizedTransaction,
    accountName: String,
    categoryName: String,
    amountsHidden: Boolean,
    onAccept: () -> Unit,
    onRemove: () -> Unit,
    onUndo: () -> Unit,
    onEdit: () -> Unit
) {
    val isRemoved = transaction.reviewStatus == ReviewStatus.REMOVED

    val cardColor = when (transaction.reviewStatus) {
        ReviewStatus.REMOVED -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f)
        ReviewStatus.ACCEPTED, ReviewStatus.EDITED -> MaterialTheme.colorScheme.surfaceContainerLow
        ReviewStatus.PENDING -> MaterialTheme.colorScheme.surfaceContainerLow
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = cardColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header: Date and Amount
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val dateStr = runCatching {
                    LocalDate.ofEpochDay(transaction.dateEpochDay).format(DateTimeFormatter.ofPattern("dd-MMM-yyyy", java.util.Locale.ENGLISH))
                }.getOrDefault("Day ${transaction.dateEpochDay}")

                Text(
                    text = dateStr,
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val formattedAmount = formatMaskedMoney(transaction.amountPaise, amountsHidden)
                val (signPrefix, isPositiveColor) = resolveReviewDisplaySign(transaction)

                Text(
                    text = "$signPrefix$formattedAmount",
                    style = MaterialTheme.typography.titleMedium.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = if (isPositiveColor) SpendTrackThemeTokens.semanticColors.positive else MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Merchant / Narration
            Text(
                text = transaction.normalizedMerchant.ifEmpty { transaction.rawNarration },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (transaction.rawNarration != transaction.normalizedMerchant) {
                Text(
                    text = transaction.rawNarration,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val mismatchPaise = transaction.interestMismatchPaise
            if (mismatchPaise != null && mismatchPaise != 0L) {
                val calcText = transaction.calculatedInterestPaise?.let { formatMaskedMoney(it, amountsHidden) }
                val diffText = if (amountsHidden) {
                    HIDDEN_AMOUNT_MASK
                } else {
                    val sign = if (mismatchPaise > 0L) "+" else "-"
                    "$sign${formatIndianMoney(kotlin.math.abs(mismatchPaise))}"
                }
                Text(
                    text = if (calcText != null) "Interest check: differs by $diffText vs calculated $calcText" else "Interest check: differs by $diffText",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = SpendTrackThemeTokens.semanticColors.warning,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Account & Category & Badges
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(100),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        accountName,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(100),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        categoryName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                // Status Pill
                val statusText = when (transaction.reviewStatus) {
                    ReviewStatus.ACCEPTED -> "Accepted"
                    ReviewStatus.EDITED -> "Edited"
                    ReviewStatus.REMOVED -> if (transaction.status == ImportStatus.EXCLUDED) "Excluded (Transfer)" else "Excluded"
                    ReviewStatus.PENDING -> when {
                        transaction.status == ImportStatus.DUPLICATE -> "Duplicate"
                        transaction.status == ImportStatus.POSSIBLE_DUPLICATE -> "Possible Dup"
                        transaction.transactionType == ImporterTransactionType.TRANSFER &&
                            transaction.destinationAccountId == null -> if (transaction.direction == Direction.CREDIT) "Transfer (Income)" else "Transfer (Review)"
                        transaction.transactionType == ImporterTransactionType.TRANSFER -> "Transfer"
                        transaction.transactionType == ImporterTransactionType.CARD_PAYMENT -> "Card Pay"
                        transaction.status == ImportStatus.NEEDS_REVIEW -> "Review"
                        else -> "New"
                    }
                }
                val statusColor = when (transaction.reviewStatus) {
                    ReviewStatus.ACCEPTED -> SpendTrackThemeTokens.semanticColors.positive
                    ReviewStatus.EDITED -> MaterialTheme.colorScheme.primary
                    ReviewStatus.REMOVED -> MaterialTheme.colorScheme.error
                    ReviewStatus.PENDING -> if (transaction.status == ImportStatus.DUPLICATE || transaction.status == ImportStatus.POSSIBLE_DUPLICATE) {
                        SpendTrackThemeTokens.semanticColors.warning
                    } else MaterialTheme.colorScheme.onSurfaceVariant
                }

                Text(
                    text = "• $statusText",
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (transaction.reviewStatus == ReviewStatus.PENDING) {
                    TextButton(onClick = onRemove, shapes = ButtonDefaults.shapes()) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    TextButton(onClick = onEdit, shapes = ButtonDefaults.shapes()) {
                        Text("Edit")
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Button(
                        onClick = onAccept,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text("Accept")
                    }
                } else {
                    TextButton(onClick = onUndo, shapes = ButtonDefaults.shapes()) {
                        Text("Undo")
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    TextButton(onClick = onEdit, shapes = ButtonDefaults.shapes()) {
                        Text("Edit")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EditTransactionDialog(
    transaction: NormalizedTransaction,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onSave: (
        merchant: String,
        amountPaise: Long,
        dateEpochDay: Long,
        type: ImporterTransactionType,
        categoryId: Long?,
        sourceAccountId: Long,
        destinationAccountId: Long?,
        isExcludedFromCalculations: Boolean
    ) -> Unit
) {
    val focusManager = LocalFocusManager.current
    var merchant by rememberSaveable(transaction.id) { mutableStateOf(transaction.normalizedMerchant) }
    val initialRupees = remember(transaction.id, transaction.amountPaise) {
        val rupees = transaction.amountPaise / 100
        val paise = Math.abs(transaction.amountPaise % 100)
        String.format(java.util.Locale.US, "%d.%02d", rupees, paise)
    }
    var amountInput by rememberSaveable(transaction.id) { mutableStateOf(initialRupees) }
    var selectedType by rememberSaveable(transaction.id) {
        mutableStateOf(resolveInitialEditTransactionType(transaction))
    }
    var selectedCategoryId by rememberSaveable(transaction.id) { mutableStateOf(transaction.categoryId) }
    var selectedSourceAccountId by rememberSaveable(transaction.id) { mutableLongStateOf(transaction.sourceAccountId) }
    var selectedDestAccountId by rememberSaveable(transaction.id) { mutableStateOf(transaction.destinationAccountId) }
    var selectedDateEpochDay by rememberSaveable(transaction.id) { mutableLongStateOf(transaction.dateEpochDay) }
    var isExcludedFromCalculations by rememberSaveable(transaction.id) { mutableStateOf(transaction.isExcludedFromCalculations) }
    var showDatePicker by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .wrapContentHeight(),
            shape = MaterialTheme.shapes.extraExtraLarge,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header
                Text(
                    text = "Edit Transaction",
                    style = MaterialTheme.typography.titleLarge
                )

                // Transaction Type Connected Group
                val importTypeOptions = listOf(
                    ImporterTransactionType.EXPENSE,
                    ImporterTransactionType.INCOME,
                    ImporterTransactionType.TRANSFER
                )
                val normalizedType = normalizeEditTransactionTypeForToggle(selectedType, transaction.direction)
                val isIncomeType = normalizedType == ImporterTransactionType.INCOME
                ExpressiveConnectedButtonGroup(
                    options = importTypeOptions,
                    selected = normalizedType,
                    onSelect = { type ->
                        focusManager.clearFocus()
                        selectedType = type
                        if (type == ImporterTransactionType.TRANSFER) {
                            if (selectedDestAccountId == selectedSourceAccountId) {
                                selectedDestAccountId = null
                            }
                        } else {
                            val nextIsIncome = type == ImporterTransactionType.INCOME
                            val currentCat = categories.firstOrNull { it.id == selectedCategoryId }
                            if (currentCat != null && currentCat.isIncomeCategory != nextIsIncome) {
                                selectedCategoryId = null
                            }
                        }
                    },
                    label = { type ->
                        when (type) {
                            ImporterTransactionType.EXPENSE -> "Expense"
                            ImporterTransactionType.INCOME -> "Income"
                            ImporterTransactionType.TRANSFER -> "Transfer"
                            else -> type.name
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (selectedType == ImporterTransactionType.INTEREST ||
                    selectedType == ImporterTransactionType.CARD_PAYMENT ||
                    selectedType == ImporterTransactionType.REFUND
                ) {
                    val subtypeLabel = when (selectedType) {
                        ImporterTransactionType.INTEREST -> "Detected subtype: Savings Interest credit"
                        ImporterTransactionType.CARD_PAYMENT -> "Detected subtype: Credit Card Payment"
                        ImporterTransactionType.REFUND -> "Detected subtype: Refund credit"
                        else -> ""
                    }
                    Text(
                        text = subtypeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // Date Picker Button
                val dateFormatted = runCatching {
                    LocalDate.ofEpochDay(selectedDateEpochDay).format(DateTimeFormatter.ofPattern("dd MMM yyyy"))
                }.getOrDefault("")
                ExpressiveDateButton(
                    label = "Date",
                    dateText = dateFormatted,
                    onClick = {
                        focusManager.clearFocus()
                        showDatePicker = true
                    }
                )

                // Merchant / Narration text field
                OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it },
                    label = { Text("Merchant / Narration") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true
                )

                // Amount text field with currency symbol prefix
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it },
                    label = { Text("Amount (₹)") },
                    prefix = {
                        Text(
                            text = "₹ ",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )

                // Category selector (hidden for transfers / card payments)
                if (normalizedType != ImporterTransactionType.TRANSFER) {
                    var catExpanded by remember { mutableStateOf(false) }
                    val selectableCategories = filterImportEditableCategories(categories, isIncomeType)
                    val currentCategory = selectableCategories.firstOrNull { it.id == selectedCategoryId }
                    Box(modifier = Modifier.fillMaxWidth()) {
                        ExpressiveSelectionField(
                            label = "Category",
                            value = currentCategory?.name ?: "None / Uncategorized",
                            expanded = catExpanded,
                            onClick = {
                                focusManager.clearFocus()
                                catExpanded = true
                            }
                        )
                        DropdownMenu(
                            expanded = catExpanded,
                            onDismissRequest = { catExpanded = false },
                            modifier = Modifier.fillMaxWidth(0.75f)
                        ) {
                            DropdownMenuItem(
                                text = { Text("None / Uncategorized") },
                                onClick = {
                                    focusManager.clearFocus()
                                    selectedCategoryId = null
                                    catExpanded = false
                                }
                            )
                            selectableCategories.forEach { cat ->
                                DropdownMenuItem(
                                    text = { Text(cat.name) },
                                    onClick = {
                                        focusManager.clearFocus()
                                        selectedCategoryId = cat.id
                                        catExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                // Account selector (Source account / From account)
                var accExpanded by remember { mutableStateOf(false) }
                val currentAccount = accounts.firstOrNull { it.id == selectedSourceAccountId }
                Box(modifier = Modifier.fillMaxWidth()) {
                    ExpressiveSelectionField(
                        label = if (normalizedType == ImporterTransactionType.TRANSFER) "From Account" else "Account",
                        value = currentAccount?.let { "${it.name}${if (it.isCreditCard) " (Credit Card)" else ""}" } ?: "Select Account",
                        expanded = accExpanded,
                        onClick = {
                            focusManager.clearFocus()
                            accExpanded = true
                        }
                    )
                    DropdownMenu(
                        expanded = accExpanded,
                        onDismissRequest = { accExpanded = false },
                        modifier = Modifier.fillMaxWidth(0.75f)
                    ) {
                        accounts.forEach { acc ->
                            DropdownMenuItem(
                                text = { Text("${acc.name}${if (acc.isCreditCard) " (Credit Card)" else ""}") },
                                onClick = {
                                    focusManager.clearFocus()
                                    selectedSourceAccountId = acc.id
                                    if (selectedDestAccountId == acc.id) {
                                        selectedDestAccountId = null
                                    }
                                    accExpanded = false
                                }
                            )
                        }
                    }
                }

                // Destination Account selector (for Transfers and paired Card Payments)
                val showDestinationSelector = selectedType == ImporterTransactionType.TRANSFER ||
                    (selectedType == ImporterTransactionType.CARD_PAYMENT &&
                        (selectedDestAccountId != null || currentAccount?.isCreditCard != true))
                if (showDestinationSelector) {
                    var dstExpanded by remember { mutableStateOf(false) }
                    val eligibleDestAccounts = SliceAccountPolicy.filterTransferDestinationAccounts(accounts, currentAccount)
                    val currentDstAccount = accounts.firstOrNull { it.id == selectedDestAccountId }
                    Box(modifier = Modifier.fillMaxWidth()) {
                        ExpressiveSelectionField(
                            label = "To Account",
                            value = currentDstAccount?.let { "${it.name}${if (it.isCreditCard) " (Credit Card)" else ""}" } ?: "Select Destination Account",
                            expanded = dstExpanded,
                            onClick = {
                                focusManager.clearFocus()
                                dstExpanded = true
                            }
                        )
                        DropdownMenu(
                            expanded = dstExpanded,
                            onDismissRequest = { dstExpanded = false },
                            modifier = Modifier.fillMaxWidth(0.75f)
                        ) {
                            eligibleDestAccounts.forEach { acc ->
                                DropdownMenuItem(
                                    text = { Text("${acc.name}${if (acc.isCreditCard) " (Credit Card)" else ""}") },
                                    onClick = {
                                        focusManager.clearFocus()
                                        selectedDestAccountId = acc.id
                                        dstExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                // Exclude from reports switch
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Exclude from calculations", style = MaterialTheme.typography.bodyMedium)
                    }
                    Switch(
                        checked = isExcludedFromCalculations,
                        onCheckedChange = { isExcludedFromCalculations = it }
                    )
                }

                val parsedPaisePreview = parsePaiseFromInput(amountInput)
                val validationError = validateEditTransactionSave(
                    amountPaise = parsedPaisePreview,
                    type = selectedType,
                    sourceAccountId = selectedSourceAccountId,
                    destinationAccountId = selectedDestAccountId,
                    accounts = accounts,
                )
                if (validationError != null) {
                    Text(
                        text = validationError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                // Action buttons: Cancel and Save
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            focusManager.clearFocus()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        Text("Cancel", textAlign = TextAlign.Center, maxLines = 1)
                    }

                    Button(
                        onClick = {
                            focusManager.clearFocus()
                            val parsedPaise = parsePaiseFromInput(amountInput)
                            val err = validateEditTransactionSave(
                                amountPaise = parsedPaise,
                                type = selectedType,
                                sourceAccountId = selectedSourceAccountId,
                                destinationAccountId = selectedDestAccountId,
                                accounts = accounts,
                            )
                            if (err != null) return@Button
                            val finalDestId = if (selectedType == ImporterTransactionType.TRANSFER ||
                                selectedType == ImporterTransactionType.CARD_PAYMENT
                            ) {
                                selectedDestAccountId
                            } else {
                                null
                            }
                            val finalCategoryId = if (normalizedType == ImporterTransactionType.TRANSFER) {
                                null
                            } else {
                                selectedCategoryId?.takeIf { id ->
                                    filterImportEditableCategories(categories, isIncomeType).any { it.id == id }
                                }
                            }
                            onSave(
                                merchant.trim(),
                                parsedPaise,
                                selectedDateEpochDay,
                                selectedType,
                                finalCategoryId,
                                selectedSourceAccountId,
                                finalDestId,
                                isExcludedFromCalculations
                            )
                        },
                        enabled = validationError == null,
                        modifier = Modifier.weight(1f),
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        Text("Save", textAlign = TextAlign.Center, maxLines = 1)
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = LocalDate.ofEpochDay(selectedDateEpochDay)
                .atStartOfDay()
                .toInstant(ZoneOffset.UTC)
                .toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let {
                            selectedDateEpochDay = Instant.ofEpochMilli(it)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                                .toEpochDay()
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("OK")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

private fun parsePaiseFromInput(input: String): Long {
    return parsePaise(input) ?: 0L
}

internal fun resolveReviewDisplaySign(transaction: NormalizedTransaction): Pair<String, Boolean> = when (transaction.transactionType) {
    ImporterTransactionType.EXPENSE,
    ImporterTransactionType.INVESTMENT,
    ImporterTransactionType.FEE,
    ImporterTransactionType.CASH_WITHDRAWAL -> "-" to false
    ImporterTransactionType.INCOME,
    ImporterTransactionType.REFUND,
    ImporterTransactionType.INTEREST -> "+" to true
    ImporterTransactionType.TRANSFER -> if (transaction.destinationAccountId == null && transaction.direction == Direction.CREDIT) {
        "+" to true
    } else {
        "" to false
    }
    ImporterTransactionType.CARD_PAYMENT -> if (transaction.destinationAccountId == null && transaction.direction == Direction.CREDIT) {
        "+" to true
    } else {
        "" to false
    }
    ImporterTransactionType.UNKNOWN -> if (transaction.direction == Direction.CREDIT) {
        "+" to true
    } else {
        "-" to false
    }
}

internal fun resolveInitialEditTransactionType(transaction: NormalizedTransaction): ImporterTransactionType = when (transaction.transactionType) {
    ImporterTransactionType.UNKNOWN -> if (transaction.direction == Direction.CREDIT) {
        ImporterTransactionType.INCOME
    } else {
        ImporterTransactionType.EXPENSE
    }
    ImporterTransactionType.INVESTMENT,
    ImporterTransactionType.FEE,
    ImporterTransactionType.CASH_WITHDRAWAL -> ImporterTransactionType.EXPENSE
    ImporterTransactionType.REFUND -> ImporterTransactionType.INCOME
    else -> transaction.transactionType
}

internal fun normalizeEditTransactionTypeForToggle(
    type: ImporterTransactionType,
    direction: Direction,
): ImporterTransactionType = when (type) {
    ImporterTransactionType.INCOME,
    ImporterTransactionType.REFUND,
    ImporterTransactionType.INTEREST -> ImporterTransactionType.INCOME
    ImporterTransactionType.TRANSFER,
    ImporterTransactionType.CARD_PAYMENT -> ImporterTransactionType.TRANSFER
    ImporterTransactionType.UNKNOWN -> if (direction == Direction.CREDIT) {
        ImporterTransactionType.INCOME
    } else {
        ImporterTransactionType.EXPENSE
    }
    else -> ImporterTransactionType.EXPENSE
}

internal fun filterImportEditableCategories(
    categories: List<CategoryEntity>,
    isIncome: Boolean,
): List<CategoryEntity> = categories.filter {
    !it.isDisabled && !it.isSystemCategory && it.isIncomeCategory == isIncome
}

internal fun validateEditTransactionSave(
    amountPaise: Long,
    type: ImporterTransactionType,
    sourceAccountId: Long,
    destinationAccountId: Long?,
    accounts: List<AccountEntity>,
): String? {
    if (amountPaise <= 0L) return "Enter a valid amount greater than ₹0"
    val sourceAcc = accounts.firstOrNull { it.id == sourceAccountId } ?: return "Select a valid account"
    return when (type) {
        ImporterTransactionType.TRANSFER -> {
            val dstId = destinationAccountId?.takeIf { it > 0L } ?: return "Select a destination account for transfer"
            if (dstId == sourceAccountId) return "Source and destination accounts must be different"
            val destAcc = accounts.firstOrNull { it.id == dstId } ?: return "Select a valid destination account"
            if (!SliceAccountPolicy.canReceiveTransaction(destAcc, TransactionType.TRANSFER, sourceAcc)) {
                "Slice Atom pockets can only receive transfers from a main Slice savings account"
            } else {
                null
            }
        }
        ImporterTransactionType.CARD_PAYMENT -> {
            val dstId = destinationAccountId?.takeIf { it > 0L }
            if (dstId != null) {
                if (dstId == sourceAccountId) return "Source and card accounts must be different"
                val destAcc = accounts.firstOrNull { it.id == dstId } ?: return "Select a valid destination account"
                if (!destAcc.isCreditCard) return "Select a destination credit card account"
                if (sourceAcc.isSliceAtom) return "Slice Atom pockets cannot fund card payments directly"
                if (!SliceAccountPolicy.canReceiveTransaction(destAcc, TransactionType.TRANSFER, sourceAcc)) {
                    "Slice Atom pockets cannot receive card payments"
                } else {
                    null
                }
            } else if (!sourceAcc.isCreditCard) {
                "Select a destination credit card account"
            } else {
                null
            }
        }
        else -> {
            val txType = if (type == ImporterTransactionType.INCOME ||
                type == ImporterTransactionType.INTEREST ||
                type == ImporterTransactionType.REFUND
            ) {
                TransactionType.INCOME
            } else {
                TransactionType.EXPENSE
            }
            val allowed = SliceAccountPolicy.canReceiveTransaction(
                target = sourceAcc,
                type = txType,
                isSystemInterest = type == ImporterTransactionType.INTEREST,
            )
            if (!allowed) {
                if (txType == TransactionType.INCOME) {
                    "Slice Atom pockets cannot receive external income"
                } else {
                    "Slice Atom pockets cannot have direct external expenses"
                }
            } else {
                null
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SuccessStage(
    successState: ImportState.Success,
    onDone: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val positiveColor = SpendTrackThemeTokens.semanticColors.positive
        ExpressiveTonalIconBadge(
            icon = Icons.Default.CheckCircle,
            contentDescription = "Success",
            containerColor = positiveColor.copy(alpha = 0.14f),
            contentColor = positiveColor,
            polygon = MaterialShapes.Cookie9Sided,
            size = 84.dp,
            iconSize = 40.dp
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Import Successful!",
            style = MaterialTheme.typography.headlineSmall
        )
        Spacer(modifier = Modifier.height(16.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StatRow("Imported Transactions", "${successState.importedCount}")
                if (successState.excludedCount > 0) {
                    StatRow("Excluded Transactions", "${successState.excludedCount}")
                }
                if (successState.duplicatesSkippedCount > 0) {
                    StatRow("Duplicates Skipped", "${successState.duplicatesSkippedCount}")
                }
                if (successState.transfersCount > 0) {
                    StatRow("Transfers Created", "${successState.transfersCount}")
                }
                if (successState.cardPaymentsCount > 0) {
                    StatRow("Card Payments Created", "${successState.cardPaymentsCount}")
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onDone,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("Done")
        }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodyMedium.tabular(), fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ErrorStage(
    message: String,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ExpressiveTonalIconBadge(
            icon = Icons.Default.ErrorOutline,
            contentDescription = "Error",
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.error,
            polygon = MaterialShapes.Cookie9Sided,
            size = 84.dp,
            iconSize = 40.dp
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Import Failed",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.error
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onDismiss,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("Dismiss")
        }
    }
}
