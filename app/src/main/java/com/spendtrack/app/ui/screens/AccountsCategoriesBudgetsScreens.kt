package com.spendtrack.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Category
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
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.BudgetEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.InterestCalculationMethod
import com.spendtrack.app.data.local.InterestCreditFrequency
import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.data.local.SliceAccountPolicy
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK
import com.spendtrack.app.domain.formatMaskedMoney
import com.spendtrack.app.data.repository.InterestBackfillPreview
import com.spendtrack.app.data.repository.InterestBackfillResult
import com.spendtrack.app.ui.ActionIcon
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.charts.expressiveCategoryPalette
import com.spendtrack.app.ui.charts.resolveCategoryColor
import com.spendtrack.app.ui.components.ExpressiveConfirmationDialog
import com.spendtrack.app.ui.components.ExpressiveDialogShape
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveSectionTitle
import com.spendtrack.app.ui.components.ExpressiveSelectionField
import com.spendtrack.app.ui.components.ExpressiveSettingsSectionHeader
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.components.ExpressiveWavyProgressBar
import com.spendtrack.app.ui.components.SpendTrackFormBottomBar
import com.spendtrack.app.ui.components.SpendTrackTonalConnectedSelector
import com.spendtrack.app.ui.components.SpendTrackTonalSwitchCard
import com.spendtrack.app.ui.components.SpendTrackTonalTextField
import com.spendtrack.app.ui.components.rememberIsTrueBlackOled
import com.spendtrack.app.ui.components.spendTrackTonalBorder
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.dashboard.CreditCardUsageCalculator
import com.spendtrack.app.ui.displayMonth
import com.spendtrack.app.domain.formatPaiseInput
import com.spendtrack.app.domain.money
import com.spendtrack.app.domain.parsePaise
import com.spendtrack.app.domain.parsePercentBps
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.ledger.ExpressiveSnapCarouselSection
import com.spendtrack.app.ui.ledger.LedgerExpressiveModalSheet
import com.spendtrack.app.ui.spending.resolveCategoryVisualKey
import com.spendtrack.app.ui.theme.SpendTrackThemeTokens
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

internal fun partitionAccountsForCarousels(
    accounts: List<AccountEntity>,
): Pair<List<AccountEntity>, List<AccountEntity>> =
    accounts.filterNot { it.isCreditCard } to accounts.filter { it.isCreditCard }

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
    onPayCard: ((AccountEntity) -> Unit)? = null,
    amountsHiddenOverride: Boolean? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    val context = LocalContext.current
    val observedHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val amountsHidden = amountsHiddenOverride ?: observedHidden
    val fontScale = LocalDensity.current.fontScale
    val isLargeAccessibilityScale = fontScale >= 1.5f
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

    val (cashAccounts, creditCards) = remember(accounts) { partitionAccountsForCarousels(accounts) }
    val assetsTotalPaise = remember(cashAccounts) { cashAccounts.sumOf { it.balancePaise } }
    val cardsTotalPaise = remember(creditCards) { creditCards.sumOf { it.balancePaise.coerceAtLeast(0L) } }
    val subtitleText = if (amountsHidden) {
        "Assets ₹•••• · Cards ₹••••"
    } else {
        "Assets ${money(assetsTotalPaise)} · Cards ${money(cardsTotalPaise)}"
    }

    LazyColumn(
        Modifier
            .fillMaxSize()
            .then(if (onSettings == null) Modifier.statusBarsPadding() else Modifier)
            .windowInsetsPadding(WindowInsets.ime)
            .testTag("AccountsLazyColumn"),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "accounts_header") {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ExpressiveScreenHeader(
                    title = "Accounts",
                    subtitle = subtitleText,
                    subtitleMaxLines = 2,
                    onBack = if (onSettings == null) onBack else null,
                    enforceMinTouchTargets = true,
                    trailingContent = {
                        if (!isLargeAccessibilityScale) {
                            FilledTonalButton(
                                onClick = {
                                    haptics.click()
                                    adding = !adding
                                },
                                shapes = ButtonDefaults.shapes(),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = if (adding) Icons.Default.Close else Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (adding) "Close" else "Add",
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        if (onSettings != null) {
                            FilledTonalIconButton(
                                onClick = { haptics.selection(); onSettings() },
                                shapes = IconButtonDefaults.shapes(),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                            }
                        }
                    },
                )
                if (isLargeAccessibilityScale) {
                    FilledTonalButton(
                        onClick = {
                            haptics.click()
                            adding = !adding
                        },
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = if (adding) Icons.Default.Close else Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (adding) "Close Add Account" else "Add account or card")
                    }
                }
            }
        }
        if (adding) item(key = "accounts_add_form") {
            val reducedMotion = rememberReducedMotionEnabled()
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = spendTrackTonalBorder(),
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Add account", style = MaterialTheme.typography.titleLarge)
                        FilledTonalIconButton(
                            onClick = { haptics.click(); adding = false },
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel")
                        }
                    }
                    SpendTrackTonalConnectedSelector(
                        options = listOf(false, true),
                        selected = card,
                        onSelect = {
                            card = it
                            if (it) addAsSliceAtom = false
                        },
                        label = { if (it) "Credit Card" else "Bank / Wallet" },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SpendTrackTonalTextField(
                        value = name,
                        onValueChange = {
                            name = it
                            if (!it.contains("slice", ignoreCase = true)) {
                                addAsSliceAtom = false
                            }
                        },
                        label = if (card) "Card name" else "Account name",
                        singleLine = true,
                    )
                    SpendTrackTonalTextField(
                        value = opening,
                        onValueChange = { opening = it },
                        label = if (card) "Current outstanding" else "Opening balance",
                        prefixText = "₹",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    if (!card) {
                        SpendTrackTonalTextField(
                            value = lastFour,
                            onValueChange = { lastFour = it.filter(Char::isDigit).take(4) },
                            label = "Account last 4 digits (optional)",
                            placeholder = "e.g. 7164",
                            supportingText = "Used to match bank SMS alerts like XX7164",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                        )
                        SpendTrackTonalTextField(
                            value = minBalance,
                            onValueChange = { minBalance = it },
                            label = "Minimum balance (AMB)",
                            prefixText = "₹",
                            placeholder = "0",
                            supportingText = "0 if account has no minimum balance requirement",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                        )
                        if (name.contains("slice", ignoreCase = true)) {
                            SpendTrackTonalSwitchCard(
                                title = "Mark as Slice Atom",
                                description = "Only accept incoming self-transfers from your main Slice savings account.",
                                checked = addAsSliceAtom,
                                onCheckedChange = { addAsSliceAtom = it },
                            )
                        }
                    }
                    if (card) {
                        SpendTrackTonalTextField(
                            value = lastFour,
                            onValueChange = { lastFour = it.filter(Char::isDigit).take(4) },
                            label = "Last four digits",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                        )
                        SpendTrackTonalTextField(
                            value = limit,
                            onValueChange = { limit = it },
                            label = "Credit limit",
                            prefixText = "₹",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            SpendTrackTonalTextField(
                                value = cycle,
                                onValueChange = { cycle = it },
                                modifier = Modifier.weight(1f),
                                label = "Statement day",
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                            )
                            SpendTrackTonalTextField(
                                value = due,
                                onValueChange = { due = it },
                                modifier = Modifier.weight(1f),
                                label = "Due day",
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                            )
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp),
                    ) { Text("Save") }
                }
            }
        }
        if (accounts.isEmpty()) {
            item(key = "accounts_empty") {
                ExpressiveEmptyStateCard(
                    title = "No Accounts Yet",
                    message = "Add a bank account, wallet, or credit card to start tracking balances.",
                    icon = Icons.Outlined.AccountBalance,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
        }
        if (cashAccounts.isNotEmpty()) {
            item(key = "cash_bank_header") {
                ExpressiveSectionTitle(
                    title = "Cash & Bank",
                    badgeText = "${cashAccounts.size}",
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            item(key = "cash_bank_carousel") {
                ExpressiveSnapCarouselSection(
                    items = cashAccounts,
                    itemKey = { "cash_${it.id}" },
                    containerTestTag = "CashBankCarouselContainer",
                    carouselTestTag = "CashBankCarousel",
                ) { account, itemModifier ->
                    val rateText = if (account.interestRateBps > 0) "${"%.2f".format(Locale.US, account.interestRateBps / 100.0)}% p.a." else null
                    val ambText = if (account.minimumBalancePaise > 0L) {
                        val minStr = if (amountsHidden) "₹••••" else money(account.minimumBalancePaise)
                        "Min: $minStr"
                    } else {
                        "Zero AMB"
                    }
                    val kindLabel = if (account.isSliceAtom) {
                        val parentName = accounts.firstOrNull { it.id == account.parentAccountId }?.name
                        if (parentName != null) "Slice Atom · $parentName" else "Slice Atom"
                    } else {
                        "Savings"
                    }
                    val maskedTag = account.maskedNumber.takeIf { it.isNotBlank() }?.let { "••$it" }
                    val metaPrimary = listOfNotNull(kindLabel, maskedTag).joinToString(" · ")
                    val metaSecondary = listOfNotNull(ambText, rateText).joinToString(" · ")
                    CashBankAccountCard(
                        name = account.name,
                        metaPrimary = metaPrimary,
                        metaSecondary = metaSecondary,
                        balanceText = if (amountsHidden) "₹••••" else money(account.balancePaise),
                        isDefault = defaultAccountId == account.id,
                        onClick = { onEditAccount(account) },
                        modifier = itemModifier.testTag("CashBankCard_${account.id}"),
                    )
                }
            }
        }
        if (creditCards.isNotEmpty()) {
            item(key = "credit_cards_header") {
                ExpressiveSectionTitle(
                    title = "Credit Cards",
                    badgeText = "${creditCards.size}",
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            item(key = "credit_cards_carousel") {
                ExpressiveSnapCarouselSection(
                    items = creditCards,
                    itemKey = { "card_${it.id}" },
                    containerTestTag = "CreditCardsCarouselContainer",
                    carouselTestTag = "CreditCardsCarousel",
                ) { account, itemModifier ->
                    CreditCardAccountCard(
                        account = account,
                        isDefault = defaultAccountId == account.id,
                        amountsHidden = amountsHidden,
                        onManage = { onEditAccount(account) },
                        onPayBill = onPayCard?.let { payCallback -> { payCallback(account) } },
                        modifier = itemModifier.testTag("CreditCardCard_${account.id}"),
                    )
                }
            }
        }
    }
}

@Immutable
internal data class CategoryDeckRadii(
    val topStart: Dp,
    val topEnd: Dp,
    val bottomStart: Dp,
    val bottomEnd: Dp,
)

internal fun resolveCategoryDeckRadii(
    index: Int,
    count: Int,
    isPressed: Boolean = false,
): CategoryDeckRadii = when {
    isPressed -> CategoryDeckRadii(26.dp, 26.dp, 26.dp, 26.dp)
    count <= 1 -> CategoryDeckRadii(28.dp, 28.dp, 28.dp, 28.dp)
    index <= 0 -> CategoryDeckRadii(28.dp, 28.dp, 8.dp, 8.dp)
    index >= count - 1 -> CategoryDeckRadii(8.dp, 8.dp, 28.dp, 28.dp)
    else -> CategoryDeckRadii(8.dp, 8.dp, 8.dp, 8.dp)
}

@Immutable
internal data class CategoriesPresentation(
    val totalCount: Int,
    val expenseCategories: List<CategoryEntity>,
    val incomeCategories: List<CategoryEntity>,
) {
    fun activeCategories(showIncomeTab: Boolean): List<CategoryEntity> =
        if (showIncomeTab) incomeCategories else expenseCategories

    fun configuredBadgeLabel(): String = "$totalCount configured"

    fun activeSectionLabel(showIncomeTab: Boolean): String =
        if (showIncomeTab) "INCOME CATEGORIES (${incomeCategories.size})"
        else "EXPENSE CATEGORIES (${expenseCategories.size})"

    fun expenseTabLabel(): String = "Expense (${expenseCategories.size})"

    fun incomeTabLabel(): String = "Income (${incomeCategories.size})"
}

internal fun shouldStackCategoriesToolbar(
    requiredSingleLineWidthPx: Int,
    maxDockContentWidth: Dp,
    density: Density,
): Boolean {
    val safetyMarginPx = with(density) { 4.dp.toPx() }
    val availableHorizontalTabTextWidthPx = with(density) {
        val toolbarWidth = (maxDockContentWidth - 12.dp - 56.dp).coerceAtLeast(0.dp)
        val tabWidth = ((toolbarWidth - 16.dp) / 2f).coerceAtLeast(0.dp)
        (tabWidth - 20.dp).coerceAtLeast(0.dp).toPx()
    }
    return requiredSingleLineWidthPx + safetyMarginPx > availableHorizontalTabTextWidthPx
}

internal fun deriveCategoriesPresentation(categories: List<CategoryEntity>): CategoriesPresentation =
    CategoriesPresentation(
        totalCount = categories.size,
        expenseCategories = categories.filter { !it.isIncomeCategory && !it.isDisabled && !it.isSystemCategory },
        incomeCategories = categories.filter { it.isIncomeCategory },
    )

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
    val colors = MaterialTheme.colorScheme
    val reducedMotion = rememberReducedMotionEnabled()
    val presentation = remember(categories) { deriveCategoriesPresentation(categories) }
    var showIncomeTab by rememberSaveable { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var addName by remember { mutableStateOf("") }
    var addIncome by remember { mutableStateOf(false) }
    var addRecordAsIncome by remember { mutableStateOf(true) }
    var managing by remember { mutableStateOf<CategoryEntity?>(null) }
    var dockHeightPx by remember { mutableIntStateOf(0) }

    val visibleCategories = presentation.activeCategories(showIncomeTab)
    val bottomInsetPadding = WindowInsets.navigationBars.union(WindowInsets.ime)
        .asPaddingValues()
        .calculateBottomPadding()
    val measuredDockContentHeight = with(LocalDensity.current) { dockHeightPx.toDp() }
    val bottomDockClearance = maxOf(measuredDockContentHeight, 88.dp) + bottomInsetPadding + 16.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .testTag("CategoriesScreenRoot"),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .testTag("CategoriesLazyColumn"),
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = 8.dp,
                bottom = bottomDockClearance,
            ),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            item(key = "categories_header", contentType = "categories_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 13.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CategoryMorphBackButton(
                            onClick = {
                                haptics.click()
                                onBack()
                            },
                            reducedMotion = reducedMotion,
                        )
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceContainerHigh,
                            border = spendTrackTonalBorder(),
                            modifier = Modifier.testTag("CategoriesConfiguredBadge"),
                        ) {
                            Text(
                                text = presentation.configuredBadgeLabel(),
                                style = MaterialTheme.typography.labelMedium
                                    .copy(fontWeight = FontWeight.SemiBold)
                                    .tabular(),
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Categories",
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontSize = 34.sp,
                            lineHeight = 40.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        autoSize = TextAutoSize.StepBased(
                            minFontSize = 22.sp,
                            maxFontSize = 34.sp,
                            stepSize = 0.5.sp,
                        ),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = presentation.activeSectionLabel(showIncomeTab),
                        style = MaterialTheme.typography.labelLarge
                            .copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                            .tabular(),
                        color = colors.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("CategoriesActiveSectionLabel"),
                    )
                }
            }
            if (visibleCategories.isEmpty()) {
                item(key = "categories_empty", contentType = "categories_empty") {
                    ExpressiveEmptyStateCard(
                        title = if (showIncomeTab) "No Income Categories" else "No Expense Categories",
                        message = "Tap + to add a custom ${if (showIncomeTab) "income" else "expense"} category.",
                        icon = Icons.Outlined.Category,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .testTag("CategoriesEmptyState"),
                    )
                }
            } else {
                itemsIndexed(
                    items = visibleCategories,
                    key = { _, category -> "category_${category.id}" },
                    contentType = { _, _ -> "category_deck_card" },
                ) { index, category ->
                    CategoryConnectedDeckCard(
                        category = category,
                        index = index,
                        totalCount = visibleCategories.size,
                        reducedMotion = reducedMotion,
                        onManage = {
                            haptics.click()
                            managing = category
                        },
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(bottomDockClearance)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            colors.background.copy(alpha = 0.78f),
                            colors.background,
                        ),
                    ),
                ),
        )

        val textMeasurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val expenseTabLabel = presentation.expenseTabLabel()
        val incomeTabLabel = presentation.incomeTabLabel()
        val tabTextStyle = MaterialTheme.typography.labelLarge
            .copy(fontWeight = FontWeight.Bold)
            .tabular()
        val requiredSingleLineWidthPx = remember(
            expenseTabLabel,
            incomeTabLabel,
            tabTextStyle,
            density,
            layoutDirection,
        ) {
            val expenseLayout = textMeasurer.measure(
                text = expenseTabLabel,
                style = tabTextStyle,
                softWrap = false,
                maxLines = 1,
            )
            val incomeLayout = textMeasurer.measure(
                text = incomeTabLabel,
                style = tabTextStyle,
                softWrap = false,
                maxLines = 1,
            )
            maxOf(
                expenseLayout.size.width,
                kotlin.math.ceil(expenseLayout.getLineRight(0)).toInt(),
                incomeLayout.size.width,
                kotlin.math.ceil(incomeLayout.getLineRight(0)).toInt(),
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .onSizeChanged { dockHeightPx = it.height }
                .padding(horizontal = 18.dp, vertical = 16.dp)
                .testTag("CategoriesFloatingDock"),
        ) {
            val useStackedToolbar = shouldStackCategoriesToolbar(
                requiredSingleLineWidthPx = requiredSingleLineWidthPx,
                maxDockContentWidth = maxWidth,
                density = density,
            )
            val toolbarShape = if (useStackedToolbar) RoundedCornerShape(28.dp) else CircleShape
            val dockTabs = listOf(
                false to expenseTabLabel,
                true to incomeTabLabel,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("CategoriesFloatingToolbar"),
                    shape = toolbarShape,
                    color = colors.surfaceContainerHighest,
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp,
                    border = if (rememberIsTrueBlackOled()) {
                        BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.40f))
                    } else null,
                ) {
                    if (useStackedToolbar) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(6.dp)
                                .selectableGroup(),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            dockTabs.forEach { (isIncomeTab, tabLabel) ->
                                CategoriesDockTabPill(
                                    label = tabLabel,
                                    isSelected = showIncomeTab == isIncomeTab,
                                    reducedMotion = reducedMotion,
                                    isStacked = true,
                                    testTag = if (isIncomeTab) "CategoriesTabIncome" else "CategoriesTabExpense",
                                    onSelect = {
                                        haptics.selection()
                                        showIncomeTab = isIncomeTab
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(6.dp)
                                .selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            dockTabs.forEach { (isIncomeTab, tabLabel) ->
                                CategoriesDockTabPill(
                                    label = tabLabel,
                                    isSelected = showIncomeTab == isIncomeTab,
                                    reducedMotion = reducedMotion,
                                    isStacked = false,
                                    testTag = if (isIncomeTab) "CategoriesTabIncome" else "CategoriesTabExpense",
                                    onSelect = {
                                        haptics.selection()
                                        showIncomeTab = isIncomeTab
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                val fabInteraction = remember { MutableInteractionSource() }
                val fabPressed by fabInteraction.collectIsPressedAsState()
                val fabCorner by animateDpAsState(
                    targetValue = if (fabPressed && !reducedMotion) 14.dp else 20.dp,
                    animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "CategoryAddFabCorner",
                )
                Surface(
                    onClick = {
                        haptics.click()
                        addIncome = showIncomeTab
                        addName = ""
                        addRecordAsIncome = true
                        adding = true
                    },
                    interactionSource = fabInteraction,
                    shape = RoundedCornerShape(fabCorner),
                    color = colors.primary,
                    contentColor = colors.onPrimary,
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .size(56.dp)
                        .pressScale(fabInteraction, targetScale = 0.92f)
                        .testTag("CategoriesAddFab"),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add category",
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }
        }
    }

    if (adding) {
        LedgerExpressiveModalSheet(
            title = "Add category",
            subtitle = "Create a custom ${if (addIncome) "income" else "expense"} category",
            onDismiss = { adding = false },
            closeContentDescription = "Cancel",
            modifier = Modifier.testTag("AddCategorySheet"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                SpendTrackTonalConnectedSelector(
                    options = listOf(false, true),
                    selected = addIncome,
                    onSelect = { addIncome = it },
                    label = { if (it) "Income" else "Expense" },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                SpendTrackTonalTextField(
                    value = addName,
                    onValueChange = { addName = it },
                    label = "Category name",
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    singleLine = true,
                )
                AnimatedVisibility(
                    visible = addIncome,
                    enter = SpendTrackMotion.expandEnter(reducedMotion),
                    exit = SpendTrackMotion.expandExit(reducedMotion),
                ) {
                    CategoryCheckboxOptionRow(
                        label = "Record as income",
                        checked = addRecordAsIncome,
                        onCheckedChange = { addRecordAsIncome = it },
                        supportingText = "Count towards monthly income (turn off for returns or refunds)",
                        testTag = "AddCategoryRecordAsIncomeRow",
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Button(
                onClick = {
                    if (addName.isBlank()) return@Button
                    haptics.confirm()
                    val createdAsIncome = addIncome
                    onAdd(addName.trim(), createdAsIncome, addRecordAsIncome)
                    showIncomeTab = createdAsIncome
                    addName = ""
                    addIncome = false
                    addRecordAsIncome = true
                    adding = false
                },
                enabled = addName.isNotBlank(),
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp),
            ) { Text("Save category") }
        }
    }

    managing?.let {
        CategoryManageDialog(
            category = it,
            onDismiss = { managing = null },
            onSave = { updated -> onUpdate(updated); managing = null },
            onDelete = { onDelete(it); managing = null },
        )
    }
}

@Composable
private fun CategoriesDockTabPill(
    label: String,
    isSelected: Boolean,
    reducedMotion: Boolean,
    isStacked: Boolean,
    testTag: String,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val tabInteraction = remember { MutableInteractionSource() }
    val tabContainer by animateColorAsState(
        targetValue = if (isSelected) colors.primaryContainer else Color.Transparent,
        animationSpec = if (reducedMotion) snap() else tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
        label = "CategoryDockTabBg",
    )
    val tabContent by animateColorAsState(
        targetValue = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
        animationSpec = if (reducedMotion) snap() else tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
        label = "CategoryDockTabFg",
    )
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .pressScale(tabInteraction, targetScale = SpendTrackMotion.ScaleButton)
            .clip(CircleShape)
            .selectable(
                selected = isSelected,
                interactionSource = tabInteraction,
                indication = LocalIndication.current,
                role = Role.Tab,
                onClick = {
                    if (!isSelected) onSelect()
                },
            )
            .testTag(testTag),
        shape = CircleShape,
        color = tabContainer,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isStacked) 14.dp else 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.labelLarge
                    .copy(fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold)
                    .tabular(),
                color = tabContent,
                textAlign = TextAlign.Center,
                maxLines = if (isStacked) 2 else 1,
                softWrap = isStacked,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CategoryCheckboxOptionRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    supportingText: String? = null,
    testTag: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = rememberSpendTrackHaptics()
    val firstLineHeightDp = with(LocalDensity.current) {
        MaterialTheme.typography.bodyMedium.lineHeight.toDp()
    }
    val checkboxTopOffset = ((firstLineHeightDp - 24.dp) / 2f).coerceAtLeast(0.dp)
    val textTopOffset = ((24.dp - firstLineHeightDp) / 2f).coerceAtLeast(0.dp)
    val labelColor = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.6f)
    val supportingColor = if (enabled) colors.onSurfaceVariant else colors.onSurfaceVariant.copy(alpha = 0.7f)
    Row(
        verticalAlignment = Alignment.Top,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { next ->
                    haptics.selection()
                    onCheckedChange(next)
                },
            )
            .padding(vertical = 12.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = checkboxTopOffset)
                .size(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = textTopOffset),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = labelColor,
            )
            if (!supportingText.isNullOrBlank()) {
                Text(
                    text = supportingText,
                    style = MaterialTheme.typography.bodySmall,
                    color = supportingColor,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CategoryMorphBackButton(
    onClick: () -> Unit,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val cornerRadius by animateDpAsState(
        targetValue = if (isPressed && !reducedMotion) 14.dp else 21.dp,
        animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "CategoryBackCorner",
    )
    val containerColor by animateColorAsState(
        targetValue = if (isPressed) colors.surfaceContainerHighest else colors.surfaceContainerHigh,
        animationSpec = if (reducedMotion) snap() else tween(SpendTrackMotion.DurationPress, easing = SpendTrackMotion.EaseOut),
        label = "CategoryBackColor",
    )
    val buttonShape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = "Back" },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .size(42.dp)
                .pressScale(interactionSource, targetScale = 0.92f),
            shape = buttonShape,
            color = containerColor,
            border = spendTrackTonalBorder(),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    tint = colors.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

private val CategoryEditIdleShape = RoundedCornerShape(19.dp)
private val CategoryEditPressedShape = RoundedCornerShape(12.dp)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CategoryConnectedDeckCard(
    category: CategoryEntity,
    index: Int,
    totalCount: Int,
    reducedMotion: Boolean,
    onManage: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val isDark = colors.background.luminance() < 0.5f
    val cardInteraction = remember { MutableInteractionSource() }
    val isPressed by cardInteraction.collectIsPressedAsState()
    val pressProgress by animateFloatAsState(
        targetValue = if (isPressed && !reducedMotion) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "DeckCardPress",
    )
    val idleShape = remember(index, totalCount) {
        val radii = resolveCategoryDeckRadii(index = index, count = totalCount, isPressed = false)
        RoundedCornerShape(
            topStart = radii.topStart,
            topEnd = radii.topEnd,
            bottomStart = radii.bottomStart,
            bottomEnd = radii.bottomEnd,
        )
    }
    val shape = when {
        pressProgress <= 0.001f -> idleShape
        else -> {
            val idleRadii = resolveCategoryDeckRadii(index = index, count = totalCount, isPressed = false)
            val pressedRadii = resolveCategoryDeckRadii(index = index, count = totalCount, isPressed = true)
            RoundedCornerShape(
                topStart = idleRadii.topStart + (pressedRadii.topStart - idleRadii.topStart) * pressProgress,
                topEnd = idleRadii.topEnd + (pressedRadii.topEnd - idleRadii.topEnd) * pressProgress,
                bottomStart = idleRadii.bottomStart + (pressedRadii.bottomStart - idleRadii.bottomStart) * pressProgress,
                bottomEnd = idleRadii.bottomEnd + (pressedRadii.bottomEnd - idleRadii.bottomEnd) * pressProgress,
            )
        }
    }
    val containerColor = if (isPressed && reducedMotion) {
        colors.surfaceContainerHigh
    } else if (pressProgress <= 0.001f) {
        colors.surfaceContainerLow
    } else {
        lerp(colors.surfaceContainerLow, colors.surfaceContainerHigh, pressProgress.coerceIn(0f, 1f))
    }

    val palette = expressiveCategoryPalette(isDark)
    val resolvedAccent = resolveCategoryColor(index, category.colorHex, palette)
    val badgeBg = if (category.isDisabled) {
        colors.surfaceContainerHighest
    } else {
        resolvedAccent.copy(alpha = if (isDark) 0.16f else 0.12f)
    }
    val badgeFg = if (category.isDisabled) colors.onSurfaceVariant else resolvedAccent
    val badgePolygon = if (category.isIncomeCategory) MaterialShapes.Cookie9Sided else MaterialShapes.Clover4Leaf
    val iconVector = remember(category.id, category.name, category.iconName, category.externalKey, category.isIncomeCategory, category.isSystemCategory) {
        resolveCategoryVisualKey(category).toIcon()
    }
    val subtitle = listOfNotNull(
        if (category.isSystemCategory) "System · Non-deletable" else null,
        if (category.isDisabled) "Disabled" else null,
    ).joinToString(" · ")

    val editInteraction = remember { MutableInteractionSource() }
    val editPressed by editInteraction.collectIsPressedAsState()
    val editPressProgress by animateFloatAsState(
        targetValue = if (editPressed && !reducedMotion) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "CategoryEditPress",
    )
    val editShape = when {
        editPressProgress <= 0.001f -> CategoryEditIdleShape
        editPressProgress >= 0.999f -> CategoryEditPressedShape
        else -> RoundedCornerShape(19.dp - 7.dp * editPressProgress)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .pressScale(cardInteraction, targetScale = 0.98f)
            .clip(shape)
            .clickable(
                interactionSource = cardInteraction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onManage,
            )
            .testTag("CategoryDeckCard_${category.id}"),
        shape = shape,
        color = containerColor,
        border = spendTrackTonalBorder(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveTonalIconBadge(
                icon = iconVector,
                contentDescription = null,
                containerColor = badgeBg,
                contentColor = badgeFg,
                polygon = badgePolygon,
                size = 42.dp,
                iconSize = 20.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = category.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (category.isDisabled) colors.onSurfaceVariant else colors.onSurface,
                    maxLines = if (fontScale >= 1.5f) 3 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = editInteraction,
                        indication = LocalIndication.current,
                        role = Role.Button,
                        onClick = onManage,
                    )
                    .semantics { contentDescription = "Edit ${category.name}" }
                    .testTag("CategoryEditButton_${category.id}"),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier
                        .size(38.dp)
                        .pressScale(editInteraction, targetScale = 0.92f),
                    shape = editShape,
                    color = colors.surfaceContainerHigh,
                    border = spendTrackTonalBorder(),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

private val ConnectedBandCardShape = RoundedCornerShape(26.dp)

@Composable
private fun BankCardChipGlyph(
    tint: Color,
    isOled: Boolean,
    modifier: Modifier = Modifier,
) {
    val fill = tint.copy(alpha = if (isOled) 0.08f else 0.10f)
    val lineColor = tint.copy(alpha = if (isOled) 0.40f else 0.44f)
    Canvas(
        modifier = modifier.size(width = 25.dp, height = 19.dp),
    ) {
        val radius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
        drawRoundRect(
            color = fill,
            cornerRadius = radius,
        )
        drawRoundRect(
            color = lineColor,
            cornerRadius = radius,
            style = Stroke(width = 1.dp.toPx()),
        )
        val strokePx = 0.9.dp.toPx()
        drawLine(
            color = lineColor,
            start = Offset(size.width * 0.34f, 0f),
            end = Offset(size.width * 0.34f, size.height),
            strokeWidth = strokePx,
        )
        drawLine(
            color = lineColor,
            start = Offset(size.width * 0.66f, 0f),
            end = Offset(size.width * 0.66f, size.height),
            strokeWidth = strokePx,
        )
        drawLine(
            color = lineColor,
            start = Offset(0f, size.height * 0.48f),
            end = Offset(size.width, size.height * 0.48f),
            strokeWidth = strokePx,
        )
    }
}

@Composable
private fun ConnectedBandCardShell(
    footerAccentColor: Color,
    isOled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    border: BorderStroke? = spendTrackTonalBorder(),
    nominalMinHeight: Dp = 234.dp,
    footerMinHeight: Dp = 0.dp,
    topBand: @Composable () -> Unit,
    balanceBand: @Composable () -> Unit,
    footerBand: @Composable ColumnScope.(footerSurface: Color) -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val cardInteraction = remember { MutableInteractionSource() }
    val stackedForLargeFont = LocalDensity.current.fontScale >= 1.5f
    val upperSurface = if (isOled) colors.surfaceContainer else colors.surfaceContainerLow
    val footerBase = when {
        isOled -> colors.surfaceContainerLowest
        isDark -> colors.surfaceContainerLowest
        else -> colors.surfaceContainer
    }
    val footerSurface = footerAccentColor.copy(
        alpha = when {
            isOled -> 0.13f
            isDark -> 0.12f
            else -> 0.11f
        },
    ).compositeOver(footerBase)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (stackedForLargeFont) Modifier else Modifier.heightIn(min = nominalMinHeight))
            .pressScale(cardInteraction, targetScale = SpendTrackMotion.ScaleRow)
            .clip(ConnectedBandCardShape)
            .clickable(
                role = Role.Button,
                interactionSource = cardInteraction,
                indication = LocalIndication.current,
                onClick = {
                    haptics.click()
                    onClick()
                },
            ),
        shape = ConnectedBandCardShape,
        color = upperSurface,
        border = border,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (stackedForLargeFont) Modifier else Modifier.heightIn(min = nominalMinHeight)),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                ) {
                    topBand()
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 12.dp),
                ) {
                    balanceBand()
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (!stackedForLargeFont && footerMinHeight > 0.dp) {
                            Modifier.heightIn(min = footerMinHeight)
                        } else {
                            Modifier
                        }
                    )
                    .background(footerSurface)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                footerBand(footerSurface)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CashBankAccountCard(
    name: String,
    metaPrimary: String,
    metaSecondary: String,
    balanceText: String,
    isDefault: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val isOled = rememberIsTrueBlackOled()
    val stackedForLargeFont = LocalDensity.current.fontScale >= 1.5f
    val isMasked = balanceText == HIDDEN_AMOUNT_MASK

    ConnectedBandCardShell(
        footerAccentColor = colors.primary,
        isOled = isOled,
        onClick = onClick,
        modifier = modifier,
        nominalMinHeight = 234.dp,
        topBand = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = if (stackedForLargeFont) Alignment.Top else Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (stackedForLargeFont) {
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = Int.MAX_VALUE,
                        )
                        if (isDefault) DefaultAccountBadge()
                    }
                } else {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.titleMedium.copy(lineHeight = 20.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isDefault) DefaultAccountBadge()
                    }
                }
                BankCardChipGlyph(tint = colors.onSurface, isOled = isOled)
            }
        },
        balanceBand = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (stackedForLargeFont) Modifier else Modifier.heightIn(min = 48.dp)),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "AVAILABLE BALANCE",
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = colors.onSurfaceVariant,
                    maxLines = if (stackedForLargeFont) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = balanceText,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp,
                    ).tabular(),
                    color = colors.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = if (isMasked) {
                        null
                    } else {
                        TextAutoSize.StepBased(
                            minFontSize = if (stackedForLargeFont) 11.sp else 14.sp,
                            maxFontSize = 24.sp,
                            stepSize = 0.5.sp,
                        )
                    },
                )
            }
        },
        footerBand = { _ ->
            Text(
                text = metaPrimary,
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = colors.onSurfaceVariant,
                maxLines = if (stackedForLargeFont) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = metaSecondary,
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = colors.onSurfaceVariant,
                maxLines = if (stackedForLargeFont) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

@Composable
private fun DefaultAccountBadge() {
    Surface(
        shape = RoundedCornerShape(100),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            text = "Default",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreditCardAccountCard(
    account: AccountEntity,
    isDefault: Boolean,
    amountsHidden: Boolean,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
    onPayBill: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val isOled = rememberIsTrueBlackOled()
    val semantic = SpendTrackThemeTokens.semanticColors
    val stackedForLargeFont = LocalDensity.current.fontScale >= 1.5f
    val summary = remember(account.balancePaise, account.creditLimitPaise) {
        CreditCardUsageCalculator.calculateForCard(account)
    }
    val isDanger = !amountsHidden && summary.hasConfiguredLimit && summary.utilizationPercent > 75f
    val isWarning = !amountsHidden && summary.hasConfiguredLimit && !isDanger && summary.isOverRecommended
    val statusColor = when {
        amountsHidden -> colors.primary
        !summary.hasConfiguredLimit -> colors.primary
        isDanger -> colors.error
        isWarning -> semantic.warning
        else -> colors.primary
    }
    val amountColor = when {
        isDanger -> colors.error
        isWarning -> semantic.warning
        else -> colors.onSurface
    }
    val accentBorder = when {
        isDanger -> colors.error
        isWarning -> semantic.warning
        else -> null
    }
    val trackColor = colors.outlineVariant.copy(alpha = 0.65f)
    val safeZoneTint = colors.primary.copy(alpha = 0.14f)
    val stopColor = colors.onSurface

    val balanceDisplay = if (amountsHidden) "₹••••" else money(summary.usedPaise)
    val limitDisplay = if (amountsHidden) "₹••••" else money(summary.limitPaise)
    val recommendedStopDisplay = if (amountsHidden) "₹••••" else money(summary.recommendedLimitPaise)
    val cardPrimaryMeta = listOfNotNull(
        account.maskedNumber.takeIf { it.isNotBlank() }?.let { "••$it" },
        account.dueDay?.let { "Due day $it" },
    ).ifEmpty { listOf("Credit card") }.joinToString(" · ")
    val cardLimitMeta = if (summary.hasConfiguredLimit) {
        if (amountsHidden) "••% used of $limitDisplay" else "${summary.utilizationPercentRounded}% used of $limitDisplay"
    } else {
        "No limit set"
    }

    ConnectedBandCardShell(
        footerAccentColor = statusColor,
        isOled = isOled,
        onClick = onManage,
        modifier = modifier,
        border = spendTrackTonalBorder(accentBorderColor = accentBorder),
        nominalMinHeight = 234.dp,
        footerMinHeight = if (summary.hasConfiguredLimit) 120.dp else 0.dp,
        topBand = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = if (stackedForLargeFont) Alignment.Top else Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (stackedForLargeFont) {
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = account.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = Int.MAX_VALUE,
                        )
                        if (isDefault) DefaultAccountBadge()
                    }
                } else {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = account.name,
                            style = MaterialTheme.typography.titleMedium.copy(lineHeight = 20.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isDefault) DefaultAccountBadge()
                    }
                }
                BankCardChipGlyph(tint = colors.onSurface, isOled = isOled)
            }
        },
        balanceBand = {
            if (stackedForLargeFont) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "OUTSTANDING",
                            style = MaterialTheme.typography.labelSmall.copy(
                                letterSpacing = 1.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = colors.onSurfaceVariant,
                            maxLines = if (stackedForLargeFont) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = balanceDisplay,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp,
                            ).tabular(),
                            color = amountColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            autoSize = if (amountsHidden) {
                                null
                            } else {
                                TextAutoSize.StepBased(
                                    minFontSize = 11.sp,
                                    maxFontSize = 24.sp,
                                    stepSize = 0.5.sp,
                                )
                            },
                        )
                    }
                    if (onPayBill != null && account.balancePaise > 0L) {
                        PayBillActionPill(onClick = onPayBill)
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "OUTSTANDING",
                            style = MaterialTheme.typography.labelSmall.copy(
                                letterSpacing = 1.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = colors.onSurfaceVariant,
                            maxLines = if (stackedForLargeFont) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = balanceDisplay,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp,
                            ).tabular(),
                            color = amountColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            autoSize = if (amountsHidden) {
                                null
                            } else {
                                TextAutoSize.StepBased(
                                    minFontSize = 14.sp,
                                    maxFontSize = 24.sp,
                                    stepSize = 0.5.sp,
                                )
                            },
                        )
                    }
                    if (onPayBill != null && account.balancePaise > 0L) {
                        PayBillActionPill(onClick = onPayBill)
                    }
                }
            }
        },
        footerBand = { footerSurface ->
            Text(
                text = cardPrimaryMeta,
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = colors.onSurfaceVariant,
                maxLines = if (stackedForLargeFont) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = cardLimitMeta,
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = colors.onSurfaceVariant,
                maxLines = if (stackedForLargeFont) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (summary.hasConfiguredLimit) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(13.dp)
                        .semantics {
                            if (amountsHidden) {
                                stateDescription = "Credit utilization hidden"
                            }
                        },
                ) {
                    val barHeight = 7.dp.toPx()
                    val barTop = (size.height - barHeight) / 2f
                    val radius = CornerRadius(barHeight / 2f, barHeight / 2f)

                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset(0f, barTop),
                        size = Size(size.width, barHeight),
                        cornerRadius = radius,
                    )
                    if (!amountsHidden) {
                        val stopX = size.width * CreditCardUsageCalculator.RECOMMENDED_STOP_FRACTION
                        drawRoundRect(
                            color = safeZoneTint,
                            topLeft = Offset(0f, barTop),
                            size = Size(stopX, barHeight),
                            cornerRadius = radius,
                        )
                        if (summary.usedPaise > 0L && summary.progress > 0f) {
                            val fillWidth = (size.width * summary.progress).coerceAtLeast(barHeight)
                            drawRoundRect(
                                color = statusColor,
                                topLeft = Offset(0f, barTop),
                                size = Size(fillWidth.coerceAtMost(size.width), barHeight),
                                cornerRadius = radius,
                            )
                        }
                        drawLine(
                            color = footerSurface,
                            start = Offset(stopX, 0f),
                            end = Offset(stopX, size.height),
                            strokeWidth = 3.5.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = stopColor.copy(alpha = 0.78f),
                            start = Offset(stopX, 0f),
                            end = Offset(stopX, size.height),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (stackedForLargeFont) Modifier else Modifier.heightIn(min = 32.dp)),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = if (amountsHidden) "••% used" else "${summary.utilizationPercentRounded}% used",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            amountsHidden -> colors.onSurfaceVariant
                            isDanger -> colors.error
                            isWarning -> semantic.warning
                            else -> colors.primary
                        },
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = if (amountsHidden) {
                            "30% rec. stop · $recommendedStopDisplay"
                        } else if (summary.isOverRecommended) {
                            "Above 30% recommended · Stop $recommendedStopDisplay"
                        } else {
                            "30% rec. stop · $recommendedStopDisplay"
                        },
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        fontWeight = if (!amountsHidden && summary.isOverRecommended) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (amountsHidden) {
                            colors.onSurfaceVariant
                        } else if (isDanger) {
                            colors.error
                        } else if (isWarning) {
                            semantic.warning
                        } else {
                            colors.onSurfaceVariant
                        },
                        maxLines = if (stackedForLargeFont) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
    )
}

@Composable
private fun PayBillActionPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(100))
            .clickable(role = Role.Button) {
                haptics.click()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(100),
            color = colors.primary,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Pay Bill",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.onPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.onPrimary,
                    modifier = Modifier.size(14.dp),
                )
            }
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
    amountsHiddenOverride: Boolean? = null,
) {
    val context = LocalContext.current
    val observedHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val amountsHidden = amountsHiddenOverride ?: observedHidden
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
        var deleteSubmitted by remember(account.id) { mutableStateOf(false) }
        ExpressiveConfirmationDialog(
            title = "Delete account?",
            confirmLabel = "Delete",
            message = "Remove \"${account.name}\" from Accounts? Accounts with transactions, active FDs, or recurring schedules cannot be deleted.",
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

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            ExpressiveScreenHeader(
                title = "Edit Account",
                onBack = onBack,
                enforceMinTouchTargets = true,
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                trailingContent = {
                    FilledTonalIconButton(
                        onClick = { haptics.click(); confirmDelete = true },
                        shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = "Delete account",
                        )
                    }
                },
            )
        },
        bottomBar = {
            SpendTrackFormBottomBar(
                buttonText = "Save Changes",
                enabled = canSaveDetails,
                onClick = {
                    if (parsedBalance == null || parsedMin == null || parsedLimit == null || parsedRateBps == null) return@SpendTrackFormBottomBar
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
            )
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
            SpendTrackTonalTextField(
                value = name,
                onValueChange = { name = it },
                label = "Name",
                singleLine = true,
            )
            SpendTrackTonalTextField(
                value = lastFour,
                onValueChange = { lastFour = it.filter(Char::isDigit).take(4) },
                label = "Last 4 digits (optional)",
                placeholder = if (account.isCreditCard) "e.g. 9642" else "e.g. 7164",
                supportingText = if (account.isCreditCard) {
                    "Used to match card SMS alerts like XX9642"
                } else {
                    "Used to match bank SMS alerts like XX7164"
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
            )

            ExpressiveSettingsSectionHeader("Balance")
            SpendTrackTonalTextField(
                value = balance,
                onValueChange = { balance = it },
                label = if (account.isCreditCard) "Current outstanding" else "Current balance",
                prefixText = "₹",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
            )
            if (!account.isCreditCard) {
                SpendTrackTonalTextField(
                    value = minBalance,
                    onValueChange = { minBalance = it },
                    label = "Minimum balance (AMB)",
                    prefixText = "₹",
                    placeholder = "0",
                    supportingText = "Enter 0 if account has no minimum balance requirement",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            }

            if (account.isCreditCard) {
                ExpressiveSettingsSectionHeader("Card Terms")
                SpendTrackTonalTextField(
                    value = limit,
                    onValueChange = { limit = it },
                    label = "Credit limit",
                    prefixText = "₹",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SpendTrackTonalTextField(
                        value = cycle,
                        onValueChange = { cycle = it.filter(Char::isDigit).take(2) },
                        modifier = Modifier.weight(1f),
                        label = "Statement day",
                        placeholder = "1–31",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                    )
                    SpendTrackTonalTextField(
                        value = due,
                        onValueChange = { due = it.filter(Char::isDigit).take(2) },
                        modifier = Modifier.weight(1f),
                        label = "Due day",
                        placeholder = "1–31",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                    )
                }
                FilledTonalButton(
                    onClick = { haptics.click(); onPayCard(account) },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text("Pay bill")
                }
            } else {
                ExpressiveSettingsSectionHeader("Interest")
                SpendTrackTonalTextField(
                    value = interestRate,
                    onValueChange = { interestRate = it },
                    label = "Interest rate (% p.a.)",
                    placeholder = "e.g. 3.5",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = spendTrackTonalBorder(),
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
                        SpendTrackTonalConnectedSelector(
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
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
            SpendTrackTonalSwitchCard(
                title = "Default account",
                description = "Pre-selected for new Expense, Income & From in Transfer",
                checked = makeDefault,
                onCheckedChange = { makeDefault = it },
            )
            if (!account.isCreditCard && isSliceAccount) {
                SpendTrackTonalSwitchCard(
                    title = "Mark as Slice Atom",
                    description = "Only accept incoming self-transfers from your main Slice savings account.",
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
                )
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
                                "Missing interest: +${formatMaskedMoney(preview.totalMissingInterestPaise, amountsHidden)}",
                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            preview.missingDays.take(6).forEach { day ->
                                Text(
                                    "${day.accrualDate.format(previewDateFmt)} · EOD ${formatMaskedMoney(day.eodBalancePaise, amountsHidden)} -> +${formatMaskedMoney(day.amountPaise, amountsHidden)}",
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
                            "Balance: ${formatMaskedMoney(preview.currentBalancePaise, amountsHidden)} -> ${formatMaskedMoney(preview.projectedBalancePaise, amountsHidden)}",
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
                            haptics.click()
                            backfillBusy = true
                            onApplyBackfillInterest(account.id) { result ->
                                backfillBusy = false
                                backfillPreview = null
                                result.onSuccess { res ->
                                    haptics.confirm()
                                    balance = formatPaiseInput(res.newBalancePaise)
                                    backfillStatus = "Added ${res.postedCount} missing days (+${formatMaskedMoney(res.addedInterestPaise, amountsHidden)})" +
                                        if (res.fixedDateCount > 0) " and aligned ${res.fixedDateCount} shifted dates." else "."
                                }.onFailure { err ->
                                    haptics.reject()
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
    val reducedMotion = rememberReducedMotionEnabled()
    var actionSubmitted by remember(category.id) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!actionSubmitted) onDismiss() },
        shape = ExpressiveDialogShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Manage category", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (!isSystemProtected) name = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSystemProtected,
                    label = { Text("Category name") },
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                CategoryCheckboxOptionRow(
                    label = "Income category",
                    checked = income,
                    onCheckedChange = { income = it },
                    enabled = !isSystemProtected,
                    testTag = "ManageCategoryIncomeRow",
                )
                AnimatedVisibility(
                    visible = income,
                    enter = SpendTrackMotion.expandEnter(reducedMotion),
                    exit = SpendTrackMotion.expandExit(reducedMotion),
                ) {
                    CategoryCheckboxOptionRow(
                        label = "Record as income",
                        checked = recordAsIncome,
                        onCheckedChange = { recordAsIncome = it },
                        enabled = !isSystemProtected,
                        supportingText = "Count towards monthly income (turn off for returns or refunds)",
                        testTag = "ManageCategoryRecordAsIncomeRow",
                    )
                }
                CategoryCheckboxOptionRow(
                    label = "Disable category (hide from new transactions)",
                    checked = disabled,
                    onCheckedChange = { disabled = it },
                    enabled = !isSystemProtected,
                    testTag = "ManageCategoryDisableRow",
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (isSystemProtected) {
                        "System category used automatically for settlement round-offs and cannot be deleted."
                    } else {
                        "Default categories and categories used by transactions or budgets cannot be deleted."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ManageCategoryExplanatoryText"),
                )
            }
        },
        confirmButton = {
            if (!isSystemProtected) {
                Button(
                    onClick = {
                        if (!actionSubmitted) {
                            actionSubmitted = true
                            haptics.confirm()
                            onSave(
                                category.copy(
                                    name = name.trim(),
                                    isIncomeCategory = income,
                                    isDisabled = disabled,
                                    recordAsIncome = if (income) recordAsIncome else true,
                                ),
                            )
                        }
                    },
                    enabled = !actionSubmitted && name.isNotBlank(),
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) { Text("Save") }
            } else {
                TextButton(
                    onClick = { haptics.click(); onDismiss() },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) { Text("Done") }
            }
        },
        dismissButton = {
            if (!isSystemProtected) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!category.isSystemFallback) {
                        TextButton(
                            onClick = {
                                if (!actionSubmitted) {
                                    actionSubmitted = true
                                    haptics.reject()
                                    onDelete()
                                }
                            },
                            enabled = !actionSubmitted,
                            shapes = ButtonDefaults.shapes(),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("Delete")
                        }
                    }
                    TextButton(
                        onClick = { if (!actionSubmitted) { haptics.click(); onDismiss() } },
                        enabled = !actionSubmitted,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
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
    amountsHiddenOverride: Boolean? = null,
) {
    val context = LocalContext.current
    val observedHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val amountsHidden = amountsHiddenOverride ?: observedHidden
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
                Modifier
                    .fillMaxWidth()
                    .semantics {
                        if (amountsHidden) {
                            stateDescription = "Budget amounts hidden"
                        }
                    },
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
                                    color = when {
                                        amountsHidden -> MaterialTheme.colorScheme.surfaceContainerHighest
                                        overBudget -> MaterialTheme.colorScheme.errorContainer
                                        else -> MaterialTheme.colorScheme.primaryContainer
                                    }
                                ) {
                                    Text(
                                        if (amountsHidden) "••%" else "$pct%",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold).tabular(),
                                        color = when {
                                            amountsHidden -> MaterialTheme.colorScheme.onSurfaceVariant
                                            overBudget -> MaterialTheme.colorScheme.onErrorContainer
                                            else -> MaterialTheme.colorScheme.onPrimaryContainer
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                "${formatMaskedMoney(used, amountsHidden)} / ${formatMaskedMoney(budget.limitPaise, amountsHidden)}",
                                style = MaterialTheme.typography.titleMedium.tabular(),
                                fontWeight = FontWeight.Bold
                            )
                        }
                        ActionIcon(Icons.Default.Delete, "Delete budget", MaterialTheme.colorScheme.error) { haptics.reject(); onDelete(budget) }
                    }
                    ExpressiveWavyProgressBar(
                        progress = if (amountsHidden) 0f else progress,
                        color = when {
                            amountsHidden -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            overBudget -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.primary
                        },
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                }
            }
        }
    }
}
