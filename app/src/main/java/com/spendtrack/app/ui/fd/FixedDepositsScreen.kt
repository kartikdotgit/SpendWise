package com.spendtrack.app.ui.fd

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CompoundingFrequency
import com.spendtrack.app.data.local.FixedDepositCalculator
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.FixedDepositStatus
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.domain.parsePercentBps
import com.spendtrack.app.ui.components.ExpressiveConnectedButtonGroup
import com.spendtrack.app.ui.components.ExpressiveDateButton
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveSelectionField
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.formatEpochDate
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK
import com.spendtrack.app.domain.formatIndianMoney
import com.spendtrack.app.domain.formatMaskedMoney
import com.spendtrack.app.domain.parsePaise
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FixedDepositsScreen(
    fixedDeposits: List<FixedDepositEntity>,
    accounts: List<AccountEntity>,
    onBack: () -> Unit,
    onAdd: (
        name: String,
        linkedAccountId: Long,
        principalPaise: Long,
        interestRateBps: Int,
        startDateEpochDay: Long,
        maturityDateEpochDay: Long,
        maturityAmountPaise: Long,
        description: String,
        compoundingFrequency: CompoundingFrequency,
        isExisting: Boolean
    ) -> Unit,
    onUpdate: (FixedDepositEntity) -> Unit,
    onDelete: (FixedDepositEntity) -> Unit,
    onMature: (Long) -> Unit,
    bottomContentPadding: Dp = 16.dp,
    applyStatusBarPadding: Boolean = true,
    onSettings: (() -> Unit)? = null,
    onFormVisibilityChange: (Boolean) -> Unit = {},
    amountsHiddenOverride: Boolean? = null,
) {
    val context = LocalContext.current
    val observedHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val amountsHidden = amountsHiddenOverride ?: observedHidden
    val haptics = rememberSpendTrackHaptics()
    var isFormVisible by remember { mutableStateOf(false) }
    var editingFd by remember { mutableStateOf<FixedDepositEntity?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0: Active, 1: Matured
    LaunchedEffect(isFormVisible) {
        onFormVisibilityChange(isFormVisible)
    }
    DisposableEffect(Unit) {
        onDispose { onFormVisibilityChange(false) }
    }

    val eligibleAccounts = remember(accounts) { accounts.filterNot { it.isCreditCard || it.isSliceAtom } }
    val accountMap = remember(accounts) { accounts.associateBy { it.id } }

    if (isFormVisible) {
        FixedDepositFormScreen(
            accounts = eligibleAccounts,
            initial = editingFd,
            amountsHidden = amountsHidden,
            onBack = {
                isFormVisible = false
                editingFd = null
            },
            onSave = { fd ->
                if (editingFd == null) {
                    onAdd(
                        fd.name,
                        fd.linkedAccountId,
                        fd.principalPaise,
                        fd.interestRateBps,
                        fd.startDateEpochDay,
                        fd.maturityDateEpochDay,
                        fd.maturityAmountPaise,
                        fd.description,
                        fd.compoundingFrequency,
                        fd.isExisting
                    )
                } else {
                    onUpdate(fd)
                }
                isFormVisible = false
                editingFd = null
            },
            onDelete = { fd ->
                onDelete(fd)
                isFormVisible = false
                editingFd = null
            },
            onMature = { id ->
                onMature(id)
                isFormVisible = false
                editingFd = null
            }
        )
    } else {
        val (activeDeposits, maturedDeposits) = remember(fixedDeposits) {
            val active = ArrayList<FixedDepositEntity>()
            val matured = ArrayList<FixedDepositEntity>()
            for (fd in fixedDeposits) {
                if (fd.status == FixedDepositStatus.ACTIVE) active.add(fd)
                else if (fd.status == FixedDepositStatus.MATURED) matured.add(fd)
            }
            active to matured
        }
        val activePrincipalPaise = remember(activeDeposits) { activeDeposits.sumOf { it.principalPaise } }
        val activeMaturityPaise = remember(activeDeposits) { activeDeposits.sumOf { it.maturityAmountPaise } }
        val displayedDeposits = if (selectedTab == 0) activeDeposits else maturedDeposits
        val todayEpochDay = LocalDate.now().toEpochDay()

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(if (applyStatusBarPadding) Modifier.statusBarsPadding() else Modifier)
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding + 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                ExpressiveScreenHeader(
                    title = "Fixed deposits",
                    subtitle = "${activeDeposits.size} active deposits",
                    titleStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
                    onBack = if (onSettings == null) onBack else null,
                    trailingContent = if (onSettings != null) {
                        {
                            val settingsInteraction = remember { MutableInteractionSource() }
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
                    } else null
                )
            }

            item {
                val reducedMotion = rememberReducedMotionEnabled()
                Card(
                    modifier = Modifier.fillMaxWidth().animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ExpressiveTonalIconBadge(
                            icon = Icons.Outlined.Savings,
                            contentDescription = null,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            polygon = MaterialShapes.Cookie12Sided,
                            size = 46.dp,
                            iconSize = 22.dp
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Active principal", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(formatMaskedMoney(activePrincipalPaise, amountsHidden), style = MaterialTheme.typography.titleLarge.tabular(), fontWeight = FontWeight.Bold)
                            Text(
                                "${activeDeposits.size} Active · ${maturedDeposits.size} Matured · Maturity: ${if (amountsHidden) HIDDEN_AMOUNT_MASK else formatMaturityAmount(activeMaturityPaise)}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                val addInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = {
                        haptics.click()
                        editingFd = null
                        isFormVisible = true
                    },
                    shapes = ButtonDefaults.shapes(),
                    interactionSource = addInteraction,
                    modifier = Modifier.fillMaxWidth().height(50.dp).pressScale(addInteraction)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Add fixed deposit")
                }
            }

            item {
                ExpressiveConnectedButtonGroup(
                    options = listOf(0, 1),
                    selected = selectedTab,
                    onSelect = { selectedTab = it },
                    label = { if (it == 0) "Active (${activeDeposits.size})" else "Matured (${maturedDeposits.size})" },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (displayedDeposits.isEmpty()) {
                item {
                    ExpressiveEmptyStateCard(
                        title = if (selectedTab == 0) "No active fixed deposits" else "No matured fixed deposits",
                        message = "Tap 'Add fixed deposit' above to track a deposit.",
                        icon = Icons.Outlined.Savings
                    )
                }
            }

            items(displayedDeposits, key = { it.id }) { fd ->
                val accountName = accountMap[fd.linkedAccountId]?.name ?: "Account"
                val isDue = fd.status == FixedDepositStatus.ACTIVE && todayEpochDay >= fd.maturityDateEpochDay

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    fd.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "Linked account: $accountName",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (fd.isExisting) {
                                    Surface(
                                        shape = RoundedCornerShape(100),
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest
                                    ) {
                                        Text(
                                            "Existing",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(100),
                                    color = if (fd.status == FixedDepositStatus.ACTIVE) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        fd.status.name.lowercase().replaceFirstChar { it.uppercase() },
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (fd.status == FixedDepositStatus.ACTIVE) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1.25f)) {
                                Text("Principal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                Text(formatMaskedMoney(fd.principalPaise, amountsHidden), style = MaterialTheme.typography.titleSmall.tabular(), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                            }
                            Column(modifier = Modifier.weight(0.95f)) {
                                Text("Interest rate", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                Text(String.format(Locale.US, "%.2f%%", fd.interestRateBps / 100.0), style = MaterialTheme.typography.titleSmall.tabular(), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                Text(fd.compoundingFrequency.displayName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                            Column(modifier = Modifier.weight(1.1f), horizontalAlignment = Alignment.End) {
                                Text("Maturity amount", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End, maxLines = 1)
                                Text(if (amountsHidden) HIDDEN_AMOUNT_MASK else formatMaturityAmount(fd.maturityAmountPaise), style = MaterialTheme.typography.titleSmall.tabular(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "${formatDate(fd.startDateEpochDay)} → ${formatDate(fd.maturityDateEpochDay)}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (fd.description.isNotBlank()) {
                            Text(fd.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isDue) {
                                Button(
                                    onClick = {
                                        haptics.confirm()
                                        onMature(fd.id)
                                    },
                                    shapes = ButtonDefaults.shapes()
                                ) {
                                    Text("Mature now")
                                }
                            }
                            FilledTonalIconButton(
                                onClick = {
                                    haptics.click()
                                    editingFd = fd
                                    isFormVisible = true
                                },
                                shapes = IconButtonDefaults.shapes(),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit FD")
                            }
                            FilledTonalIconButton(
                                onClick = {
                                    haptics.reject()
                                    onDelete(fd)
                                },
                                shapes = IconButtonDefaults.shapes(),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                                    contentColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete FD")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FixedDepositFormScreen(
    accounts: List<AccountEntity>,
    initial: FixedDepositEntity? = null,
    onBack: () -> Unit,
    onSave: (FixedDepositEntity) -> Unit,
    onDelete: ((FixedDepositEntity) -> Unit)? = null,
    onMature: ((Long) -> Unit)? = null,
    amountsHidden: Boolean = false,
) {
    val haptics = rememberSpendTrackHaptics()
    val isEditing = initial != null
    val isMatured = initial?.status == FixedDepositStatus.MATURED

    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var accountIndex by remember(initial?.id, accounts) {
        mutableIntStateOf(accounts.indexOfFirst { it.id == initial?.linkedAccountId }.coerceAtLeast(0))
    }
    var principal by remember(initial?.id) {
        mutableStateOf(initial?.let { String.format(Locale.US, "%.2f", it.principalPaise / 100.0) }.orEmpty())
    }
    var interestRate by remember(initial?.id) {
        mutableStateOf(initial?.let { String.format(Locale.US, "%.2f", it.interestRateBps / 100.0) }.orEmpty())
    }
    var startDateEpochDay by remember(initial?.id) {
        mutableLongStateOf(initial?.startDateEpochDay ?: LocalDate.now().toEpochDay())
    }
    var maturityDateEpochDay by remember(initial?.id) {
        mutableLongStateOf(initial?.maturityDateEpochDay ?: LocalDate.now().plusYears(1).toEpochDay())
    }
    var description by remember(initial?.id) { mutableStateOf(initial?.description.orEmpty()) }
    var frequency by remember(initial?.id) { mutableStateOf(initial?.compoundingFrequency ?: CompoundingFrequency.QUARTERLY) }
    var isExisting by remember(initial?.id) { mutableStateOf(initial?.isExisting ?: false) }

    var accountMenuExpanded by remember { mutableStateOf(false) }
    var compoundingMenuExpanded by remember { mutableStateOf(false) }
    var showStartDatePicker by remember { mutableStateOf(false) }
    var showMaturityDatePicker by remember { mutableStateOf(false) }

    val selectedAccount = accounts.getOrNull(accountIndex)

    val principalPaise = parsePaise(principal)
    val rateBps = parsePercentBps(interestRate)

    val initialMaturityPaise = initial?.maturityAmountPaise ?: 0L
    val calculatedMaturityAmountPaise = remember(principalPaise, rateBps, startDateEpochDay, maturityDateEpochDay, frequency, isMatured) {
        if (isMatured) {
            initialMaturityPaise
        } else if (principalPaise == null || rateBps == null) {
            0L
        } else {
            FixedDepositCalculator.calculateMaturityAmountPaise(
                principalPaise = principalPaise,
                interestRateBps = rateBps,
                startDateEpochDay = startDateEpochDay,
                maturityDateEpochDay = maturityDateEpochDay,
                frequency = frequency
            )
        }
    }

    // Available balance calculation
    val availableBalance = if (selectedAccount == null) 0L else {
        if (isEditing && initial.status == FixedDepositStatus.ACTIVE && selectedAccount.id == initial.linkedAccountId && !initial.isExisting) {
            selectedAccount.balancePaise + initial.principalPaise
        } else {
            selectedAccount.balancePaise
        }
    }

    // Validation
    val isNameValid = name.isNotBlank()
    val isAccountValid = selectedAccount != null
    val isPrincipalValid = principalPaise != null && principalPaise > 0
    val isRateValid = rateBps != null && !interestRate.trim().startsWith("-")
    val isDateValid = maturityDateEpochDay > startDateEpochDay
    val isMaturityAmountValid = principalPaise != null && calculatedMaturityAmountPaise >= principalPaise
    val isBalanceSufficient = isMatured || isExisting || principalPaise == null || availableBalance >= principalPaise

    val canSave = isNameValid && isAccountValid && isPrincipalValid && isRateValid && isDateValid && isMaturityAmountValid && isBalanceSufficient

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        ExpressiveScreenHeader(
            title = if (initial == null) "Add Fixed Deposit" else if (isMatured) "Edit Matured Deposit" else "Edit Fixed Deposit",
            titleStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
            onBack = onBack
        )

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("FD name") },
            shape = MaterialTheme.shapes.medium,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        // Linked account selector
        Box(Modifier.fillMaxWidth()) {
            ExpressiveSelectionField(
                label = "Linked account",
                value = selectedAccount?.name ?: "Select account",
                supportingText = selectedAccount?.let { "Available: ${formatMaskedMoney(availableBalance, amountsHidden)}" },
                expanded = accountMenuExpanded,
                onClick = { if (!isMatured && accounts.isNotEmpty()) accountMenuExpanded = true }
            )
            DropdownMenu(expanded = accountMenuExpanded, onDismissRequest = { accountMenuExpanded = false }) {
                accounts.forEachIndexed { index, account ->
                    val accountAvail = if (isEditing && initial.status == FixedDepositStatus.ACTIVE && account.id == initial.linkedAccountId && !initial.isExisting) {
                        account.balancePaise + initial.principalPaise
                    } else {
                        account.balancePaise
                    }
                    DropdownMenuItem(
                        text = { Text("${account.name} · ${formatMaskedMoney(accountAvail, amountsHidden)}") },
                        onClick = {
                            haptics.selection()
                            accountIndex = index
                            accountMenuExpanded = false
                        }
                    )
                }
            }
        }

        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isMatured) { haptics.selection(); isExisting = !isExisting }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Checkbox(
                    checked = isExisting,
                    onCheckedChange = { haptics.selection(); isExisting = it },
                    enabled = !isMatured
                )
                Column(Modifier.padding(start = 8.dp)) {
                    Text("Record as existing deposit", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Balance will not be deducted from the linked account",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        OutlinedTextField(
            value = principal,
            onValueChange = { principal = it },
            label = { Text("Principal amount (₹)") },
            isError = principalPaise == null,
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            enabled = !isMatured,
            modifier = Modifier.fillMaxWidth()
        )

        if (!isBalanceSufficient && selectedAccount != null) {
            Text(
                "Insufficient balance. Available: ${formatMaskedMoney(availableBalance, amountsHidden)}",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        OutlinedTextField(
            value = interestRate,
            onValueChange = { interestRate = it },
            label = { Text("Interest rate (% p.a.)") },
            isError = !isRateValid,
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            enabled = !isMatured,
            modifier = Modifier.fillMaxWidth()
        )

        // Compounding frequency selector
        Box(Modifier.fillMaxWidth()) {
            ExpressiveSelectionField(
                label = "Compounding frequency",
                value = frequency.displayName,
                expanded = compoundingMenuExpanded,
                onClick = { if (!isMatured) compoundingMenuExpanded = true }
            )
            DropdownMenu(expanded = compoundingMenuExpanded, onDismissRequest = { compoundingMenuExpanded = false }) {
                CompoundingFrequency.entries.forEach { item ->
                    DropdownMenuItem(
                        text = { Text(item.displayName) },
                        onClick = {
                            haptics.selection()
                            frequency = item
                            compoundingMenuExpanded = false
                        }
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ExpressiveDateButton(
                label = "Start date",
                dateText = formatDate(startDateEpochDay),
                onClick = { if (!isMatured) showStartDatePicker = true },
                modifier = Modifier.weight(1f)
            )
            ExpressiveDateButton(
                label = "Maturity date",
                dateText = formatDate(maturityDateEpochDay),
                onClick = { if (!isMatured) showMaturityDatePicker = true },
                modifier = Modifier.weight(1f)
            )
        }

        if (!isDateValid) {
            Text(
                "Maturity date must be after start date.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        OutlinedTextField(
            value = if (amountsHidden) HIDDEN_AMOUNT_MASK else formatMaturityAmount(calculatedMaturityAmountPaise),
            onValueChange = {},
            label = { Text("Maturity amount") },
            shape = MaterialTheme.shapes.medium,
            readOnly = true,
            singleLine = true,
            enabled = !isMatured,
            modifier = Modifier.fillMaxWidth(),
            supportingText = {
                val interestPaise = (calculatedMaturityAmountPaise - (principalPaise ?: 0L).coerceAtLeast(0L)).coerceAtLeast(0L)
                Text(
                    "Estimated interest: ${formatMaskedMoney(interestPaise, amountsHidden)} · Compounded ${frequency.displayName.lowercase()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        )

        if (!isMaturityAmountValid && isPrincipalValid) {
            Text(
                "Maturity amount must be at least the principal amount.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text("Description (optional)") },
            shape = MaterialTheme.shapes.medium,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        if (isMatured) {
            Text(
                "This deposit is MATURED. Accounting fields cannot be altered.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(8.dp))

        @OptIn(ExperimentalMaterial3ExpressiveApi::class)
        Button(
            onClick = {
                val linkedAccount = selectedAccount ?: return@Button
                if (principalPaise == null || rateBps == null) return@Button
                haptics.confirm()
                onSave(
                    (initial ?: FixedDepositEntity(
                        name = name.trim(),
                        linkedAccountId = linkedAccount.id,
                        principalPaise = principalPaise,
                        interestRateBps = rateBps,
                        startDateEpochDay = startDateEpochDay,
                        maturityDateEpochDay = maturityDateEpochDay,
                        maturityAmountPaise = calculatedMaturityAmountPaise,
                    )).copy(
                        id = initial?.id ?: 0L,
                        name = name.trim(),
                        linkedAccountId = linkedAccount.id,
                        principalPaise = principalPaise,
                        interestRateBps = rateBps,
                        startDateEpochDay = startDateEpochDay,
                        maturityDateEpochDay = maturityDateEpochDay,
                        maturityAmountPaise = calculatedMaturityAmountPaise,
                        description = description.trim(),
                        status = initial?.status ?: FixedDepositStatus.ACTIVE,
                        compoundingFrequency = frequency,
                        isExisting = isExisting
                    )
                )
            },
            enabled = canSave,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Text(if (initial == null) "Save Fixed Deposit" else "Save Changes")
        }

        if (initial != null) {
            val isDue = !isMatured && maturityDateEpochDay <= LocalDate.now().toEpochDay()
            @OptIn(ExperimentalMaterial3ExpressiveApi::class)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isDue && onMature != null) {
                    Button(
                        onClick = {
                            haptics.confirm()
                            onMature(initial.id)
                        },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Mature now")
                    }
                }
                if (onDelete != null) {
                    OutlinedButton(
                        onClick = {
                            haptics.reject()
                            onDelete(initial)
                        },
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Delete")
                    }
                }
                OutlinedButton(
                    onClick = {
                        haptics.click()
                        onBack()
                    },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }
            }
        }
    }

    if (showStartDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = LocalDate.ofEpochDay(startDateEpochDay)
                .atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showStartDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    haptics.confirm()
                    pickerState.selectedDateMillis?.let {
                        startDateEpochDay = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                    }
                    showStartDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showStartDatePicker = false }) { Text("Cancel") }
            }
        ) { DatePicker(state = pickerState) }
    }

    if (showMaturityDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = LocalDate.ofEpochDay(maturityDateEpochDay)
                .atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showMaturityDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    haptics.confirm()
                    pickerState.selectedDateMillis?.let {
                        maturityDateEpochDay = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                    }
                    showMaturityDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showMaturityDatePicker = false }) { Text("Cancel") }
            }
        ) { DatePicker(state = pickerState) }
    }
}

private fun money(paise: Long) = formatIndianMoney(paise)

private fun formatMaturityAmount(paise: Long) = FixedDepositCalculator.formatMaturityAmount(paise)

private fun formatDate(epochDay: Long): String = formatEpochDate(epochDay)
