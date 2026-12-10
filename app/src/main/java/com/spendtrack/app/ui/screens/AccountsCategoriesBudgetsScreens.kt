package com.spendtrack.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.BudgetEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.InterestCalculationMethod
import com.spendtrack.app.data.local.InterestCreditFrequency
import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.data.local.SliceAccountPolicy
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.InterestBackfillPreview
import com.spendtrack.app.data.repository.InterestBackfillResult
import com.spendtrack.app.ui.ActionIcon
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveConnectedButtonGroup
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveSelectionField
import com.spendtrack.app.ui.components.ExpressiveSettingsSectionHeader
import com.spendtrack.app.ui.components.ExpressiveWavyProgressBar
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.dashboard.CreditCardUsageCalculator
import com.spendtrack.app.ui.displayMonth
import com.spendtrack.app.domain.formatPaiseInput
import com.spendtrack.app.domain.money
import com.spendtrack.app.domain.parsePaise
import com.spendtrack.app.domain.parsePercentBps
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AccountsScreen(
    accounts: List<AccountEntity>,
    bottomContentPadding: Dp = 0.dp,
    defaultAccountId: Long? = null,
    onBack: () -> Unit,
    onAdd: (String, Boolean, Long, String, Long?, Int?, Int?, Long, Boolean, Long?) -> Unit,
    onEditAccount: (AccountEntity) -> Unit,
    onSettings: (() -> Unit)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    var adding by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var opening by remember { mutableStateOf("") }
    var minBalance by remember { mutableStateOf("0") }
    var card by remember { mutableStateOf(false) }
    var lastFour by remember { mutableStateOf("") }
    var limit by remember { mutableStateOf("") }
    var cycle by remember { mutableStateOf("") }
    var due by remember { mutableStateOf("") }
    var addAsSliceAtom by remember { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize().then(if (onSettings == null) Modifier.statusBarsPadding() else Modifier).padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Accounts",
                subtitle = "${accounts.size} total accounts",
                onBack = if (onSettings == null) onBack else null,
                trailingContent = if (onSettings != null) {
                    {
                        FilledTonalIconButton(
                            onClick = { haptics.selection(); onSettings() },
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        ) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                        }
                    }
                } else null
            )
        }
        if (adding) item {
            val reducedMotion = rememberReducedMotionEnabled()
            Card(
                modifier = Modifier.fillMaxWidth().animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Add account", style = MaterialTheme.typography.titleLarge)
                        ActionIcon(Icons.Default.Close, "Cancel", onClick = { adding = false })
                    }
                    ExpressiveConnectedButtonGroup(
                        options = listOf(false, true),
                        selected = card,
                        onSelect = {
                            card = it
                            if (it) addAsSliceAtom = false
                        },
                        label = { if (it) "Credit Card" else "Bank / Wallet" },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        name,
                        {
                            name = it
                            if (!it.contains("slice", ignoreCase = true)) {
                                addAsSliceAtom = false
                            }
                        },
                        Modifier.fillMaxWidth(),
                        label = { Text(if (card) "Card name" else "Account name") },
                        shape = MaterialTheme.shapes.medium,
                        singleLine = true
                    )
                    OutlinedTextField(opening, { opening = it }, Modifier.fillMaxWidth(), label = { Text(if (card) "Current outstanding (₹)" else "Opening balance (₹)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    if (!card) {
                        OutlinedTextField(
                            lastFour,
                            { lastFour = it.filter(Char::isDigit).take(4) },
                            Modifier.fillMaxWidth(),
                            label = { Text("Account last 4 digits (optional)") },
                            placeholder = { Text("e.g. 7164") },
                            supportingText = { Text("Used to match bank SMS alerts like XX7164") },
                            shape = MaterialTheme.shapes.medium,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true
                        )
                        OutlinedTextField(
                            minBalance,
                            { minBalance = it },
                            Modifier.fillMaxWidth(),
                            label = { Text("Minimum balance (AMB) (₹)") },
                            placeholder = { Text("0") },
                            supportingText = { Text("0 if account has no minimum balance requirement") },
                            shape = MaterialTheme.shapes.medium,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true
                        )
                        if (name.contains("slice", ignoreCase = true)) {
                            SliceAtomToggleListItem(
                                checked = addAsSliceAtom,
                                onCheckedChange = {
                                    haptics.selection()
                                    addAsSliceAtom = it
                                },
                            )
                        }
                    }
                    if (card) {
                        OutlinedTextField(lastFour, { lastFour = it.filter(Char::isDigit).take(4) }, Modifier.fillMaxWidth(), label = { Text("Last four digits") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                        OutlinedTextField(limit, { limit = it }, Modifier.fillMaxWidth(), label = { Text("Credit limit (₹)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(cycle, { cycle = it }, Modifier.weight(1f), label = { Text("Statement day") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                            OutlinedTextField(due, { due = it }, Modifier.weight(1f), label = { Text("Due day") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                        }
                    }
                    val openingPaise = parsePaise(opening)
                    val minimumPaise = if (card) 0L else parsePaise(minBalance)?.coerceAtLeast(0L)
                    val limitPaise = if (card) parsePaise(limit) else 0L
                    val amountsValid = openingPaise != null && minimumPaise != null && limitPaise != null
                    if (!amountsValid) {
                        Text("Enter amounts within the supported range.", color = MaterialTheme.colorScheme.error)
                    }
                    Button(
                        onClick = {
                            if (openingPaise == null || minimumPaise == null || limitPaise == null) return@Button
                            haptics.confirm()
                            val isSliceAtom = !card && name.contains("slice", ignoreCase = true) && addAsSliceAtom
                            val parentSliceId = if (isSliceAtom) {
                                SliceAccountPolicy.findPrimaryMainSliceAccount(accounts, defaultAccountId = defaultAccountId)?.id
                            } else null
                            onAdd(
                                name.trim(),
                                card,
                                openingPaise,
                                lastFour,
                                limitPaise.takeIf { card && it > 0 },
                                cycle.toIntOrNull()?.takeIf { card && it in 1..31 },
                                due.toIntOrNull()?.takeIf { card && it in 1..31 },
                                minimumPaise,
                                isSliceAtom,
                                parentSliceId,
                            )
                            name = ""; opening = ""; minBalance = "0"; card = false; lastFour = ""; limit = ""; cycle = ""; due = ""; addAsSliceAtom = false; adding = false
                        },
                        enabled = name.isNotBlank() && amountsValid,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) { Text("Save") }
                }
            }
        } else item {
            val addInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = { haptics.click(); adding = true },
                shapes = ButtonDefaults.shapes(),
                interactionSource = addInteraction,
                modifier = Modifier.fillMaxWidth().height(50.dp).pressScale(addInteraction)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add account or card")
            }
        }
        items(accounts, key = { it.id }) { account ->
            if (account.isCreditCard) {
                CreditCardAccountCard(
                    account = account,
                    isDefault = defaultAccountId == account.id,
                    onManage = { onEditAccount(account) }
                )
            } else {
                val rateText = if (account.interestRateBps > 0) "${"%.2f".format(Locale.US, account.interestRateBps / 100.0)}% p.a." else null
                val ambText = if (account.minimumBalancePaise > 0L) "Min: ${money(account.minimumBalancePaise)}" else "Zero AMB"
                val kindLabel = if (account.isSliceAtom) {
                    val parentName = accounts.firstOrNull { it.id == account.parentAccountId }?.name
                    if (parentName != null) "Slice Atom · $parentName" else "Slice Atom"
                } else "Savings"
                val baseSubtitle = listOfNotNull(kindLabel, rateText, ambText).joinToString(" · ")
                val subtitle = if (defaultAccountId == account.id) "Default · $baseSubtitle" else baseSubtitle
                ManageableCard(account.name, money(account.balancePaise), subtitle) { onEditAccount(account) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CategoriesScreen(
    categories: List<CategoryEntity>,
    onBack: () -> Unit,
    onAdd: (String, Boolean, Boolean) -> Unit,
    onUpdate: (CategoryEntity) -> Unit,
    onDelete: (CategoryEntity) -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    var adding by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var income by remember { mutableStateOf(false) }
    var recordAsIncome by remember { mutableStateOf(true) }
    var showIncomeTab by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf<CategoryEntity?>(null) }
    val incomeCategories = categories.filter { it.isIncomeCategory }
    val expenseCategories = remember(categories) {
        categories.filter { !it.isIncomeCategory && !it.isDisabled && !it.isSystemCategory }
    }
    val visibleCategories = if (showIncomeTab) incomeCategories else expenseCategories
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Categories",
                subtitle = "${categories.size} configured",
                onBack = onBack
            )
        }
        if (adding) item {
            val reducedMotion = rememberReducedMotionEnabled()
            Card(
                modifier = Modifier.fillMaxWidth().animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Add category", style = MaterialTheme.typography.titleLarge)
                        ActionIcon(Icons.Default.Close, "Cancel", onClick = { adding = false })
                    }
                    ExpressiveConnectedButtonGroup(
                        options = listOf(false, true),
                        selected = income,
                        onSelect = {
                            income = it
                            showIncomeTab = it
                        },
                        label = { if (it) "Income" else "Expense" },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Category name") }, shape = MaterialTheme.shapes.medium, singleLine = true)
                    AnimatedVisibility(visible = income) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { haptics.selection(); recordAsIncome = !recordAsIncome }
                                .padding(vertical = 4.dp)
                        ) {
                            Checkbox(recordAsIncome, { haptics.selection(); recordAsIncome = it })
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("Record as income", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Count towards monthly income (turn off for returns or refunds)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Button(
                        onClick = {
                            haptics.confirm()
                            val createdAsIncome = income
                            onAdd(name.trim(), createdAsIncome, recordAsIncome)
                            showIncomeTab = createdAsIncome
                            name = ""
                            income = false
                            recordAsIncome = true
                            adding = false
                        },
                        enabled = name.isNotBlank(),
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) { Text("Save category") }
                }
            }
        } else item {
            val addInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = {
                    haptics.click()
                    income = showIncomeTab
                    adding = true
                },
                shapes = ButtonDefaults.shapes(),
                interactionSource = addInteraction,
                modifier = Modifier.fillMaxWidth().height(50.dp).pressScale(addInteraction)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add category")
            }
        }
        item {
            ExpressiveConnectedButtonGroup(
                options = listOf(false, true),
                selected = showIncomeTab,
                onSelect = {
                    showIncomeTab = it
                    if (adding) income = it
                },
                label = { isIncome ->
                    if (isIncome) "Income (${incomeCategories.size})"
                    else "Expense (${expenseCategories.size})"
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (visibleCategories.isEmpty()) {
            item {
                Text(
                    text = if (showIncomeTab) "No income categories" else "No expense categories",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        items(visibleCategories, key = { it.id }) { category ->
            val subtitle = listOfNotNull(
                if (category.isSystemCategory) "System · Non-deletable" else null,
                if (category.isDisabled) "Disabled" else null,
            ).joinToString(" · ")
            ManageableCard(category.name, "", subtitle) { haptics.click(); managing = category }
        }
    }
    managing?.let { CategoryManageDialog(it, onDismiss = { managing = null }, onSave = { onUpdate(it); managing = null }, onDelete = { onDelete(it); managing = null }) }
}

@Composable
private fun ManageableCard(title: String, value: String, subtitle: String, onManage: () -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    val cardInteraction = remember { MutableInteractionSource() }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(cardInteraction, targetScale = 0.985f)
            .clickable(interactionSource = cardInteraction, indication = null) {
                haptics.click()
                onManage()
            },
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (value.isNotBlank()) Text(value, style = MaterialTheme.typography.titleMedium.tabular(), fontWeight = FontWeight.Bold)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ActionIcon(Icons.Default.Edit, "Manage", onClick = { haptics.click(); onManage() })
        }
    }
}

@Composable
private fun CreditCardAccountCard(
    account: AccountEntity,
    isDefault: Boolean,
    onManage: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val cardInteraction = remember { MutableInteractionSource() }
    val summary = remember(account.balancePaise, account.creditLimitPaise) {
        CreditCardUsageCalculator.calculateForCard(account)
    }
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val statusColor = when {
        !summary.hasConfiguredLimit -> MaterialTheme.colorScheme.primary
        summary.utilizationPercent > 75f -> MaterialTheme.colorScheme.error
        summary.isOverRecommended -> if (isDark) Color(0xFFFFB74D) else Color(0xFFB45309)
        else -> MaterialTheme.colorScheme.primary
    }
    val badgeBg = when {
        !summary.hasConfiguredLimit -> MaterialTheme.colorScheme.surfaceContainerHighest
        summary.utilizationPercent > 75f -> MaterialTheme.colorScheme.errorContainer
        summary.isOverRecommended -> if (isDark) Color(0xFF4A2E00) else Color(0xFFFEF3C7)
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val badgeFg = when {
        !summary.hasConfiguredLimit -> MaterialTheme.colorScheme.onSurfaceVariant
        summary.utilizationPercent > 75f -> MaterialTheme.colorScheme.onErrorContainer
        summary.isOverRecommended -> if (isDark) Color(0xFFFFD180) else Color(0xFF92400E)
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    val cardBg = MaterialTheme.colorScheme.surfaceContainerLow
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val safeZoneTint = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    val stopColor = MaterialTheme.colorScheme.onSurface

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(cardInteraction, targetScale = 0.985f)
            .clickable(interactionSource = cardInteraction, indication = null) {
                haptics.click()
                onManage()
            },
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = cardBg)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            account.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isDefault) {
                            Surface(
                                shape = RoundedCornerShape(100),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    "Default",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            money(summary.usedPaise),
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            fontWeight = FontWeight.Bold
                        )
                        if (summary.hasConfiguredLimit) {
                            Text(
                                "used of ${money(summary.limitPaise)}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 1.dp)
                            )
                        } else {
                            Text(
                                if (account.maskedNumber.isNotBlank()) "••${account.maskedNumber} · No limit set" else "Credit card · No limit set",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 1.dp)
                            )
                        }
                    }
                }
                ActionIcon(Icons.Default.Edit, "Edit Account", onClick = { haptics.click(); onManage() })
            }

            if (summary.hasConfiguredLimit) {
                Canvas(
                    modifier = Modifier.fillMaxWidth().height(20.dp)
                ) {
                    val barHeight = 10.dp.toPx()
                    val barTop = (size.height - barHeight) / 2f
                    val radius = CornerRadius(barHeight / 2f, barHeight / 2f)

                    // Base track (0%..100%)
                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset(0f, barTop),
                        size = Size(size.width, barHeight),
                        cornerRadius = radius
                    )
                    // Subtle 0%..30% safe zone tint
                    val stopX = size.width * CreditCardUsageCalculator.RECOMMENDED_STOP_FRACTION
                    drawRoundRect(
                        color = safeZoneTint,
                        topLeft = Offset(0f, barTop),
                        size = Size(stopX, barHeight),
                        cornerRadius = radius
                    )
                    // Actual usage bar
                    if (summary.usedPaise > 0L && summary.progress > 0f) {
                        val fillWidth = (size.width * summary.progress).coerceAtLeast(barHeight)
                        drawRoundRect(
                            color = statusColor,
                            topLeft = Offset(0f, barTop),
                            size = Size(fillWidth.coerceAtMost(size.width), barHeight),
                            cornerRadius = radius
                        )
                    }
                    // 30% recommended stop marker with contrast halo
                    drawLine(
                        color = cardBg,
                        start = Offset(stopX, barTop - 4.dp.toPx()),
                        end = Offset(stopX, barTop + barHeight + 4.dp.toPx()),
                        strokeWidth = 4.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = stopColor,
                        start = Offset(stopX, barTop - 3.dp.toPx()),
                        end = Offset(stopX, barTop + barHeight + 3.dp.toPx()),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(100),
                        color = badgeBg
                    ) {
                        Text(
                            "${summary.utilizationPercentRounded}% used",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        "30% rec. stop · ${money(summary.recommendedLimitPaise)}",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SliceAtomToggleListItem(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    ListItem(
        supportingContent = {
            Text("Only accept incoming self-transfers from your main Slice savings account.")
        },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
    ) {
        Text("Mark as Slice Atom")
    }
}

@Composable
private fun AccountSettingSwitchCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String = "",
    title: @Composable () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val switchInteraction = remember { MutableInteractionSource() }
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .toggleable(
                value = checked,
                interactionSource = switchInteraction,
                indication = LocalIndication.current,
                role = Role.Switch,
                onValueChange = {
                    haptics.selection()
                    onCheckedChange(it)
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
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                title()
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(
                checked = checked,
                onCheckedChange = null,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun EditAccountScreen(
    account: AccountEntity,
    accounts: List<AccountEntity> = emptyList(),
    isDefaultAccount: Boolean = false,
    onSetDefaultAccount: (Boolean) -> Unit = {},
    onBack: () -> Unit,
    onSave: (AccountEntity) -> Unit,
    onDelete: () -> Unit,
    onPayCard: (AccountEntity) -> Unit,
    onPreviewBackfillInterest: (suspend (Long) -> Result<InterestBackfillPreview>)? = null,
    onApplyBackfillInterest: ((Long, (Result<InterestBackfillResult>) -> Unit) -> Unit)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    val scope = rememberCoroutineScope()
    var backfillPreview by remember(account.id) { mutableStateOf<InterestBackfillPreview?>(null) }
    var backfillBusy by remember(account.id) { mutableStateOf(false) }
    var backfillStatus by remember(account.id) { mutableStateOf<String?>(null) }
    var name by remember(account.id) { mutableStateOf(account.name) }
    var makeDefault by remember(account.id, isDefaultAccount) { mutableStateOf(isDefaultAccount) }
    var balance by remember(account.id) { mutableStateOf(formatPaiseInput(account.balancePaise)) }
    var minBalance by remember(account.id) {
        mutableStateOf(
            if (account.minimumBalancePaise > 0) {
                if (account.minimumBalancePaise % 100L == 0L) (account.minimumBalancePaise / 100).toString()
                else formatPaiseInput(account.minimumBalancePaise)
            } else "0"
        )
    }
    var interestRate by remember(account.id) {
        mutableStateOf(if (account.interestRateBps > 0) formatPaiseInput(account.interestRateBps.toLong()) else "")
    }
    var interestFreq by remember(account.id) {
        mutableStateOf(runCatching { InterestCreditFrequency.valueOf(account.interestCreditFrequency) }.getOrDefault(InterestCreditFrequency.QUARTERLY))
    }
    var lastFour by remember(account.id) { mutableStateOf(account.maskedNumber) }
    var limit by remember(account.id) { mutableStateOf(account.creditLimitPaise?.let(::formatPaiseInput).orEmpty()) }
    var cycle by remember(account.id) { mutableStateOf(account.statementCycleDay?.toString().orEmpty()) }
    var due by remember(account.id) { mutableStateOf(account.dueDay?.toString().orEmpty()) }
    var isSliceAtom by remember(account.id) { mutableStateOf(account.isSliceAtom) }
    var parentAccountId by remember(account.id) { mutableStateOf(account.parentAccountId) }
    var confirmDelete by remember { mutableStateOf(false) }

    val editedAccountForSliceCheck = remember(account, name, isSliceAtom) {
        account.copy(
            name = name.trim().ifBlank { account.name },
            isSliceAtom = isSliceAtom,
        )
    }
    val isSliceAccount = remember(editedAccountForSliceCheck) {
        SliceAccountPolicy.isSliceAccount(editedAccountForSliceCheck)
    }
    val primaryMainSlice = remember(accounts, account.id) {
        SliceAccountPolicy.findPrimaryMainSliceAccount(
            accounts = accounts,
            excludeAccountId = account.id,
        )
    }

    val parsedCycle = cycle.toIntOrNull()
    val parsedDue = due.toIntOrNull()
    val parsedBalance = parsePaise(balance)
    val parsedMin = if (account.isCreditCard) 0L else parsePaise(minBalance)?.coerceAtLeast(0L)
    val parsedLimit = if (account.isCreditCard) parsePaise(limit) else 0L
    val parsedRateBps = if (account.isCreditCard) 0 else parsePercentBps(interestRate)
    val editValidationError = when {
        name.trim().isBlank() -> "Enter an account name."
        parsedBalance == null || parsedMin == null || parsedLimit == null || parsedRateBps == null ->
            "Enter amounts and interest within the supported range."
        !account.isCreditCard && interestRate.trim().startsWith("-") -> "Interest rate cannot be negative."
        account.isCreditCard && cycle.isNotBlank() && (parsedCycle == null || parsedCycle !in 1..31) ->
            "Statement day must be between 1 and 31."
        account.isCreditCard && due.isNotBlank() && (parsedDue == null || parsedDue !in 1..31) ->
            "Due day must be between 1 and 31."
        else -> null
    }
    val canSaveDetails = editValidationError == null

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Delete account?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    "Remove \"${account.name}\" from Accounts? Accounts with transactions, active FDs, or recurring schedules cannot be deleted.",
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
                        text = "Edit Account",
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
                            contentDescription = "Delete account",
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
                        if (parsedBalance == null || parsedMin == null || parsedLimit == null || parsedRateBps == null) return@Button
                        haptics.confirm()
                        onSetDefaultAccount(makeDefault)
                        val finalIsSliceAtom = !account.isCreditCard && isSliceAccount && isSliceAtom
                        val finalParentAccountId = if (finalIsSliceAtom) {
                            parentAccountId?.takeIf { pid ->
                                pid != account.id && accounts.any {
                                    it.id == pid && SliceAccountPolicy.isMainSliceSavingsAccount(it)
                                }
                            } ?: primaryMainSlice?.id
                        } else {
                            null
                        }
                        onSave(
                            account.copy(
                                name = name.trim(),
                                balancePaise = parsedBalance,
                                maskedNumber = lastFour,
                                creditLimitPaise = parsedLimit.takeIf { account.isCreditCard && it > 0 },
                                statementCycleDay = parsedCycle?.takeIf { account.isCreditCard && it in 1..31 },
                                dueDay = parsedDue?.takeIf { account.isCreditCard && it in 1..31 },
                                minimumBalancePaise = parsedMin,
                                interestRateBps = parsedRateBps,
                                interestCalculationMethod = InterestCalculationMethod.DAILY.name,
                                interestCreditFrequency = interestFreq.name,
                                isSliceAtom = finalIsSliceAtom,
                                parentAccountId = finalParentAccountId,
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
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveSettingsSectionHeader("Details")
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Name", maxLines = 1, softWrap = false) },
                shape = MaterialTheme.shapes.medium,
                singleLine = true,
            )
            OutlinedTextField(
                value = lastFour,
                onValueChange = { lastFour = it.filter(Char::isDigit).take(4) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Last 4 digits (optional)", maxLines = 1, softWrap = false) },
                placeholder = { Text(if (account.isCreditCard) "e.g. 9642" else "e.g. 7164") },
                supportingText = {
                    Text(
                        if (account.isCreditCard) "Used to match card SMS alerts like XX9642"
                        else "Used to match bank SMS alerts like XX7164"
                    )
                },
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
            )

            ExpressiveSettingsSectionHeader("Balance")
            OutlinedTextField(
                value = balance,
                onValueChange = { balance = it },
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text(
                        if (account.isCreditCard) "Current outstanding" else "Current balance",
                        maxLines = 1,
                        softWrap = false,
                    )
                },
                prefix = { Text("₹") },
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
            )
            if (!account.isCreditCard) {
                OutlinedTextField(
                    value = minBalance,
                    onValueChange = { minBalance = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Minimum balance (AMB)", maxLines = 1, softWrap = false) },
                    prefix = { Text("₹") },
                    placeholder = { Text("0") },
                    supportingText = { Text("Enter 0 if account has no minimum balance requirement") },
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            }

            if (account.isCreditCard) {
                ExpressiveSettingsSectionHeader("Card Terms")
                OutlinedTextField(
                    value = limit,
                    onValueChange = { limit = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Credit limit", maxLines = 1, softWrap = false) },
                    prefix = { Text("₹") },
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = cycle,
                        onValueChange = { cycle = it.filter(Char::isDigit).take(2) },
                        modifier = Modifier.weight(1f),
                        label = { Text("Statement day", maxLines = 1, softWrap = false) },
                        placeholder = { Text("1–31") },
                        shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = due,
                        onValueChange = { due = it.filter(Char::isDigit).take(2) },
                        modifier = Modifier.weight(1f),
                        label = { Text("Due day", maxLines = 1, softWrap = false) },
                        placeholder = { Text("1–31") },
                        shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                    )
                }
                FilledTonalButton(
                    onClick = { haptics.click(); onPayCard(account) },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Pay bill")
                }
            } else {
                ExpressiveSettingsSectionHeader("Interest")
                OutlinedTextField(
                    value = interestRate,
                    onValueChange = { interestRate = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Interest rate (% p.a.)", maxLines = 1, softWrap = false) },
                    placeholder = { Text("e.g. 3.5") },
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Interest posting frequency",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ExpressiveConnectedButtonGroup(
                            options = InterestCreditFrequency.entries.toList(),
                            selected = interestFreq,
                            onSelect = { interestFreq = it },
                            label = { it.displayName },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Text(
                    text = "Calculated from daily closing balances and credited ${interestFreq.displayName.lowercase()}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                if ((interestFreq == InterestCreditFrequency.DAILY || SavingsInterestCalculator.isSliceSfbAccount(account)) &&
                    onPreviewBackfillInterest != null && onApplyBackfillInterest != null
                ) {
                    FilledTonalButton(
                        onClick = {
                            haptics.click()
                            backfillBusy = true
                            backfillStatus = null
                            scope.launch {
                                onPreviewBackfillInterest(account.id)
                                    .onSuccess { preview ->
                                        backfillBusy = false
                                        backfillPreview = preview
                                    }
                                    .onFailure { err ->
                                        backfillBusy = false
                                        backfillStatus = err.localizedMessage ?: "Unable to preview missing interest"
                                    }
                            }
                        },
                        enabled = !backfillBusy,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (backfillBusy) "Scanning daily ledger…" else "Recalculate & Backfill Missing Interest")
                    }
                    backfillStatus?.let { statusMsg ->
                        Text(
                            statusMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }

            ExpressiveSettingsSectionHeader("Settings")
            AccountSettingSwitchCard(
                checked = makeDefault,
                onCheckedChange = { makeDefault = it },
                subtitle = "Pre-selected for new Expense, Income & From in Transfer",
            ) {
                Text("Default account", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
            if (!account.isCreditCard && isSliceAccount) {
                AccountSettingSwitchCard(
                    checked = isSliceAtom,
                    onCheckedChange = { checked ->
                        isSliceAtom = checked
                        parentAccountId = if (checked) {
                            parentAccountId?.takeIf { pid ->
                                pid != account.id && accounts.any {
                                    it.id == pid && SliceAccountPolicy.isMainSliceSavingsAccount(it)
                                }
                            } ?: primaryMainSlice?.id
                        } else {
                            null
                        }
                    },
                    subtitle = "Only accept incoming self-transfers from your main Slice savings account.",
                ) {
                    Text(
                        "Mark as Slice Atom",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Text(
                text = "Accounts with transactions, active FDs, or recurring schedules cannot be deleted.",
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

    val previewDateFmt = remember { DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH) }
    backfillPreview?.let { preview ->
        val hasWork = preview.missingDays.isNotEmpty() || preview.dateShiftedRows.isNotEmpty()
        AlertDialog(
            onDismissRequest = { if (!backfillBusy) backfillPreview = null },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Daily Interest Backfill", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        preview.account.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!hasWork) {
                        Text(
                            "All daily interest postings through yesterday are present and date-aligned.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        if (preview.missingDays.isNotEmpty()) {
                            val firstDate = preview.missingDays.first().accrualDate.format(previewDateFmt)
                            val lastDate = preview.missingDays.last().accrualDate.format(previewDateFmt)
                            Text(
                                "Missing days: ${preview.missingDays.size} ($firstDate to $lastDate)",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                "Missing interest: +${money(preview.totalMissingInterestPaise)}",
                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            preview.missingDays.take(6).forEach { day ->
                                Text(
                                    "${day.accrualDate.format(previewDateFmt)} · EOD ${money(day.eodBalancePaise)} -> +${money(day.amountPaise)}",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (preview.missingDays.size > 6) {
                                Text(
                                    "… and ${preview.missingDays.size - 6} more missing days",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (preview.dateShiftedRows.isNotEmpty()) {
                            Text(
                                "Date-shifted interest entries to align (accrual + 1): ${preview.dateShiftedRows.size}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        Text(
                            "Balance: ${money(preview.currentBalancePaise)} -> ${money(preview.projectedBalancePaise)}",
                            style = MaterialTheme.typography.labelLarge.tabular(),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            },
            confirmButton = {
                if (hasWork && onApplyBackfillInterest != null) {
                    Button(
                        onClick = {
                            haptics.confirm()
                            backfillBusy = true
                            onApplyBackfillInterest(account.id) { result ->
                                backfillBusy = false
                                backfillPreview = null
                                result.onSuccess { res ->
                                    balance = formatPaiseInput(res.newBalancePaise)
                                    backfillStatus = "Added ${res.postedCount} missing days (+${money(res.addedInterestPaise)})" +
                                        if (res.fixedDateCount > 0) " and aligned ${res.fixedDateCount} shifted dates." else "."
                                }.onFailure { err ->
                                    backfillStatus = err.localizedMessage ?: "Backfill failed"
                                }
                            }
                        },
                        enabled = !backfillBusy,
                        shapes = ButtonDefaults.shapes()
                    ) { Text(if (backfillBusy) "Applying…" else "Apply Backfill") }
                } else {
                    TextButton(onClick = { backfillPreview = null }, shapes = ButtonDefaults.shapes()) { Text("Close") }
                }
            },
            dismissButton = {
                if (hasWork) {
                    TextButton(
                        onClick = { if (!backfillBusy) backfillPreview = null },
                        enabled = !backfillBusy,
                        shapes = ButtonDefaults.shapes()
                    ) { Text("Cancel") }
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CategoryManageDialog(category: CategoryEntity, onDismiss: () -> Unit, onSave: (CategoryEntity) -> Unit, onDelete: () -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    var name by remember(category.id) { mutableStateOf(category.name) }
    var income by remember(category.id) { mutableStateOf(category.isIncomeCategory) }
    var recordAsIncome by remember(category.id) { mutableStateOf(category.recordAsIncome) }
    var disabled by remember(category.id) { mutableStateOf(category.isDisabled) }
    val isSystemProtected = category.isSystemCategory
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Manage category", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (!isSystemProtected) name = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSystemProtected,
                    label = { Text("Category name") },
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(income, { if (!isSystemProtected) { haptics.selection(); income = it } }, enabled = !isSystemProtected)
                    Text("Income category")
                }
                AnimatedVisibility(visible = income) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isSystemProtected) { haptics.selection(); recordAsIncome = !recordAsIncome }
                            .padding(vertical = 4.dp)
                    ) {
                        Checkbox(recordAsIncome, { if (!isSystemProtected) { haptics.selection(); recordAsIncome = it } }, enabled = !isSystemProtected)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Record as income", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Count towards monthly income (turn off for returns or refunds)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(disabled, { if (!isSystemProtected) { haptics.selection(); disabled = it } }, enabled = !isSystemProtected)
                    Text("Disable category (hide from new transactions)")
                }
                Text(
                    if (isSystemProtected) "System category used automatically for settlement round-offs and cannot be deleted."
                    else "Default categories and categories used by transactions or budgets cannot be deleted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            if (!isSystemProtected) {
                Button({ haptics.confirm(); onSave(category.copy(name = name.trim(), isIncomeCategory = income, isDisabled = disabled, recordAsIncome = if (income) recordAsIncome else true)) }, enabled = name.isNotBlank(), shapes = ButtonDefaults.shapes()) { Text("Save") }
            } else {
                TextButton(onClick = { haptics.click(); onDismiss() }, shapes = ButtonDefaults.shapes()) { Text("Done") }
            }
        },
        dismissButton = {
            if (!isSystemProtected) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!category.isSystemFallback) {
                        TextButton(
                            onClick = { haptics.reject(); onDelete() },
                            shapes = ButtonDefaults.shapes(),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text("Delete")
                        }
                    }
                    TextButton(onClick = { haptics.click(); onDismiss() }, shapes = ButtonDefaults.shapes()) {
                        Text("Cancel")
                    }
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BudgetsScreen(
    budgets: List<BudgetEntity>,
    categories: List<CategoryEntity>,
    transactions: List<TransactionEntity>,
    onBack: () -> Unit,
    onSave: (Long, String, Long) -> Unit,
    onDelete: (BudgetEntity) -> Unit,
    ensureMonth: (String) -> Unit,
    bottomContentPadding: Dp = 0.dp,
    applyStatusBarPadding: Boolean = true,
    onSettings: (() -> Unit)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    val month = YearMonth.now().toString()
    LaunchedEffect(month) { ensureMonth(month) }
    val expenseCategories = remember(categories) {
        categories.filter { !it.isIncomeCategory && !it.isDisabled && !it.isSystemCategory }
    }
    var adding by remember { mutableStateOf(false) }
    var selectedCategoryId by remember { mutableStateOf<Long?>(null) }
    val budgetCategory = expenseCategories.firstOrNull { it.id == selectedCategoryId }
        ?: expenseCategories.firstOrNull().takeIf { selectedCategoryId == null }
    var categoryMenu by remember { mutableStateOf(false) }
    var limit by remember { mutableStateOf("") }
    val current = remember(budgets, month) { budgets.filter { it.monthKey == month } }
    val categoryMap = remember(categories) { categories.associateBy { it.id } }
    val monthlyCategorySpending = remember(transactions, month) {
        val parsedYm = runCatching { YearMonth.parse(month) }.getOrElse { YearMonth.now() }
        val startEpoch = parsedYm.atDay(1).toEpochDay()
        val endEpoch = parsedYm.atEndOfMonth().toEpochDay()
        val map = HashMap<Long, Long>()
        for (t in transactions) {
            if (t.type == TransactionType.EXPENSE && !t.isExcludedFromCalculations && t.dateEpochDay in startEpoch..endEpoch) {
                map[t.categoryId] = (map[t.categoryId] ?: 0L) + (t.mySharePaise ?: t.amountPaise)
            }
        }
        map
    }
    LazyColumn(
        Modifier
            .fillMaxSize()
            .then(if (applyStatusBarPadding) Modifier.statusBarsPadding() else Modifier)
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Budget",
                onBack = if (onSettings == null) onBack else null,
                trailingContent = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(100),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                displayMonth(month),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                        if (onSettings != null) {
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
                    }
                }
            )
        }
        if (adding) item {
            val reducedMotion = rememberReducedMotionEnabled()
            Card(
                modifier = Modifier.fillMaxWidth().animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("New category budget", style = MaterialTheme.typography.titleLarge)
                        ActionIcon(Icons.Default.Close, "Cancel", onClick = { adding = false })
                    }
                    Box(Modifier.fillMaxWidth()) {
                        ExpressiveSelectionField(
                            label = "Category",
                            value = budgetCategory?.name ?: "Choose",
                            expanded = categoryMenu,
                            onClick = { if (expenseCategories.isNotEmpty()) categoryMenu = true }
                        )
                        DropdownMenu(categoryMenu, { categoryMenu = false }) { expenseCategories.forEach { category -> DropdownMenuItem({ Text(category.name) }, { haptics.selection(); selectedCategoryId = category.id; categoryMenu = false }) } }
                    }
                    val limitPaise = parsePaise(limit)
                    OutlinedTextField(limit, { limit = it }, Modifier.fillMaxWidth(), label = { Text("Monthly limit (₹)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    Button(
                        onClick = {
                            val target = budgetCategory ?: return@Button
                            val amount = limitPaise ?: return@Button
                            haptics.confirm()
                            onSave(target.id, month, amount)
                            limit = ""
                            adding = false
                        },
                        enabled = limitPaise != null && limitPaise > 0L && budgetCategory != null,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) { Text("Save budget") }
                }
            }
        } else item {
            val addInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = { haptics.click(); adding = true },
                shapes = ButtonDefaults.shapes(),
                interactionSource = addInteraction,
                modifier = Modifier.fillMaxWidth().height(50.dp).pressScale(addInteraction)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add budget")
            }
        }
        if (current.isEmpty()) item {
            ExpressiveEmptyStateCard(
                title = "No Budgets",
                message = "Set monthly spending caps per category to keep tabs on spending.",
                icon = Icons.Outlined.PieChart
            )
        }
        items(current, key = { it.id }) { budget ->
            val category = categoryMap[budget.categoryId]?.name ?: "Category"
            val used = monthlyCategorySpending[budget.categoryId] ?: 0L
            val progress = if (budget.limitPaise > 0) (used.toFloat() / budget.limitPaise.toFloat()).coerceIn(0f, 1f) else 0f
            val pct = if (budget.limitPaise > 0) ((used * 100.0) / budget.limitPaise).roundToInt() else 0
            val overBudget = used > budget.limitPaise
            Card(
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    category,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    shape = RoundedCornerShape(100),
                                    color = if (overBudget) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        "$pct%",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold).tabular(),
                                        color = if (overBudget) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text("${money(used)} / ${money(budget.limitPaise)}", style = MaterialTheme.typography.titleMedium.tabular(), fontWeight = FontWeight.Bold)
                        }
                        ActionIcon(Icons.Default.Delete, "Delete budget", MaterialTheme.colorScheme.error) { haptics.reject(); onDelete(budget) }
                    }
                    ExpressiveWavyProgressBar(
                        progress = progress,
                        color = if (overBudget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                }
            }
        }
    }
}
