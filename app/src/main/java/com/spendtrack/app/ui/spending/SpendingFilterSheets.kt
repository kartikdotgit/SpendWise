package com.spendtrack.app.ui.spending

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.domain.formatPaiseInput
import com.spendtrack.app.domain.money
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.charts.expressiveCategoryPalette
import com.spendtrack.app.ui.charts.resolveCategoryColor
import com.spendtrack.app.ui.components.SpendTrackTonalSelectionField
import com.spendtrack.app.ui.components.SpendTrackTonalTextField
import com.spendtrack.app.ui.components.rememberIsTrueBlackOled
import com.spendtrack.app.ui.components.spendTrackTonalBorder
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics

private val SpendingSheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

@Composable
internal fun SpendingActiveFilterChipsRow(
    chips: List<SpendingActiveChip>,
    showClearAll: Boolean,
    onRemoveChip: (SpendingActiveChip) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotionEnabled()
    AnimatedVisibility(
        visible = chips.isNotEmpty(),
        enter = if (reducedMotion) {
            fadeIn(tween(SpendTrackMotion.DurationPress, easing = SpendTrackMotion.EaseOut))
        } else {
            fadeIn(tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut)) + expandVertically()
        },
        exit = if (reducedMotion) {
            fadeOut(tween(SpendTrackMotion.DurationPress, easing = SpendTrackMotion.EaseOut))
        } else {
            fadeOut(tween(SpendTrackMotion.DurationExit, easing = SpendTrackMotion.EaseOut)) + shrinkVertically()
        },
        modifier = modifier.fillMaxWidth(),
    ) {
        val colors = MaterialTheme.colorScheme
        val isDark = colors.background.luminance() < 0.5f
        val isOled = rememberIsTrueBlackOled()
        val palette = expressiveCategoryPalette(isDark)
        val haptics = rememberSpendTrackHaptics()

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("SpendingActiveChipsStrip"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(chips, key = { it.id }) { chip ->
                val catColor = (chip as? SpendingActiveChip.CategoryChip)?.let {
                    resolveCategoryColor(it.colorIndex, it.colorHex, palette)
                }
                val bgColor = when {
                    catColor != null -> catColor.copy(alpha = if (isDark) 0.18f else 0.14f)
                    else -> colors.surfaceContainerHigh
                }
                val border = when {
                    catColor != null -> BorderStroke(1.dp, catColor.copy(alpha = 0.45f))
                    isOled -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.42f))
                    else -> null
                }
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "Remove filter ${chip.label}",
                        ) {
                            haptics.selection()
                            onRemoveChip(chip)
                        }
                        .semantics { contentDescription = "Active filter: ${chip.label}. Double tap to remove." }
                        .testTag("ActiveFilterChip_${chip.id}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = bgColor,
                        border = border,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (catColor != null) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(catColor),
                                )
                            }
                            Text(
                                text = chip.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = null,
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }

            if (showClearAll) {
                item(key = "clear_all_chips") {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) {
                                haptics.selection()
                                onClearAll()
                            }
                            .testTag("SpendingClearAllChips"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Transparent,
                            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f)),
                        ) {
                            Text(
                                text = "Clear all",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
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
internal fun SpendingPeriodBottomSheet(
    options: List<PeriodOptionSummary>,
    currentPeriod: SpendingPeriodFilter,
    kindMode: SpendingKindMode,
    hasActiveSecondaryOrSearchFilters: Boolean,
    amountsHidden: Boolean,
    onSelectPeriod: (SpendingPeriodFilter) -> Unit,
    onOpenCustomRange: () -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val isOled = rememberIsTrueBlackOled()
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Expanded,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    val scopeSubtitle = remember(kindMode, hasActiveSecondaryOrSearchFilters) {
        val typePhrase = when (kindMode) {
            SpendingKindMode.EXPENSE -> "Expense totals"
            SpendingKindMode.INCOME -> "Income totals"
            SpendingKindMode.TRANSFER -> "Transfer totals"
            SpendingKindMode.ALL -> "Net totals across all types"
        }
        if (hasActiveSecondaryOrSearchFilters) {
            "$typePhrase matching active search & filters"
        } else {
            "$typePhrase for each period"
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = SpendingSheetShape,
        containerColor = colors.surfaceContainerHigh,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp)
                .testTag("SpendingPeriodBottomSheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Select Time Period",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                    Text(
                        text = scopeSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = { haptics.click(); onDismiss() },
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close period selector")
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 380.dp)
                    .testTag("SpendingPeriodList"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(options, key = { it.id }) { option ->
                    val selected = option.isSelected
                    val amountFormatted = if (amountsHidden) {
                        "₹••••"
                    } else if (kindMode == SpendingKindMode.ALL && option.totalAmountPaise != 0L) {
                        val sign = if (option.totalAmountPaise > 0L) "+" else "−"
                        "$sign${money(kotlin.math.abs(option.totalAmountPaise))}"
                    } else {
                        money(kotlin.math.abs(option.totalAmountPaise))
                    }
                    val countNoun = when {
                        option.transactionCount == 1 -> "1 transaction"
                        else -> "${option.transactionCount} transactions"
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(role = Role.Button) {
                                haptics.selection()
                                onSelectPeriod(option.filter)
                                onDismiss()
                            },
                        shape = RoundedCornerShape(18.dp),
                        color = if (selected) colors.primaryContainer else colors.surfaceContainer,
                        border = if (isOled && !selected) {
                            BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.35f))
                        } else null,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                    ),
                                    color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                                )
                                val sub = buildString {
                                    if (!option.subtitle.isNullOrBlank()) {
                                        append(option.subtitle)
                                        append(" · ")
                                    }
                                    append(countNoun)
                                }
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = if (selected) {
                                        colors.onPrimaryContainer.copy(alpha = 0.85f)
                                    } else {
                                        colors.onSurfaceVariant
                                    },
                                )
                            }
                            Text(
                                text = amountFormatted,
                                style = MaterialTheme.typography.titleSmall.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected",
                                    tint = colors.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            val customLabel = (currentPeriod as? SpendingPeriodFilter.CustomRange)?.headerTitle()
                ?: "Pick custom start & end dates"
            SpendTrackTonalSelectionField(
                label = "Custom Date Range",
                value = customLabel,
                badgeLabel = "Set",
                leadingIcon = Icons.Rounded.CalendarToday,
                onClick = {
                    haptics.click()
                    onDismiss()
                    onOpenCustomRange()
                },
                modifier = Modifier.testTag("SpendingCustomRangeButton"),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun SpendingFiltersBottomSheet(
    filterState: SpendingFilterState,
    accounts: List<AccountEntity>,
    accountMatchCounts: Map<Long, Int>,
    matchingTransactionCount: Int,
    hasRoundOffs: Boolean,
    onSelectKindMode: (SpendingKindMode) -> Unit,
    onToggleAccount: (Long) -> Unit,
    onAmountRangeChange: (TransactionAmountRange) -> Unit,
    onIncludeRoundOffsChange: (Boolean) -> Unit,
    onResetSecondaryFilters: () -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val isOled = rememberIsTrueBlackOled()
    val fontScale = LocalDensity.current.fontScale
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Expanded,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    var minText by rememberSaveable {
        mutableStateOf(filterState.amountRange.minimumPaise?.let(::formatPaiseInput).orEmpty())
    }
    var maxText by rememberSaveable {
        mutableStateOf(filterState.amountRange.maximumPaise?.let(::formatPaiseInput).orEmpty())
    }
    var rangeValidation by remember { mutableStateOf(validateCustomAmountRange(minText, maxText)) }

    // Keep local inputs synchronized when Reset clears the range externally.
    LaunchedEffect(filterState.amountRange) {
        val currentValid = validateCustomAmountRange(minText, maxText)
        if (!currentValid.isValid || currentValid.range != filterState.amountRange) {
            minText = filterState.amountRange.minimumPaise?.let(::formatPaiseInput).orEmpty()
            maxText = filterState.amountRange.maximumPaise?.let(::formatPaiseInput).orEmpty()
            rangeValidation = validateCustomAmountRange(minText, maxText)
        }
    }

    val nonCashCount = accountMatchCounts[NON_CASH_ACCOUNT_FILTER_ID] ?: 0
    val selectedPreset = SpendingAmountPreset.matchingPreset(filterState.amountRange)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = SpendingSheetShape,
        containerColor = colors.surfaceContainerHigh,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .testTag("SpendingFiltersBottomSheet"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Filters",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                )
                IconButton(
                    onClick = { haptics.click(); onDismiss() },
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close filters")
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // Transaction Scope section (preserves access to All Types & Transfers alongside chart side)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Transaction Type Scope",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    val scopeOptions = listOf(
                        SpendingKindMode.EXPENSE to "Expenses",
                        SpendingKindMode.INCOME to "Income",
                        SpendingKindMode.TRANSFER to "Transfers",
                        SpendingKindMode.ALL to "All Types",
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        scopeOptions.forEach { (modeOption, title) ->
                            val selected = filterState.kindMode == modeOption
                            FilterSheetChoiceChip(
                                label = title,
                                selected = selected,
                                isOled = isOled,
                                testTag = "FilterScope_${modeOption.name}",
                                onClick = {
                                    haptics.selection()
                                    onSelectKindMode(modeOption)
                                },
                            )
                        }
                    }
                    if (hasRoundOffs) {
                        FilterSheetChoiceChip(
                            label = if (filterState.includeRoundOffs) "Including round-offs" else "Excluding round-offs",
                            selected = !filterState.includeRoundOffs,
                            isOled = isOled,
                            testTag = "FilterRoundOffToggle",
                            onClick = {
                                haptics.selection()
                                onIncludeRoundOffsChange(!filterState.includeRoundOffs)
                            },
                        )
                    }
                }

                // Accounts & Payment Methods section (multi-select with real counts & Bank/Card distinction)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Accounts & Payment Methods",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    if (accounts.isEmpty() && nonCashCount == 0) {
                        Text(
                            text = "No payment accounts available.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            accounts.forEach { account ->
                                val count = accountMatchCounts[account.id] ?: 0
                                val kindHint = when {
                                    account.isCreditCard -> "Card"
                                    account.name.contains("cash", ignoreCase = true) ||
                                        account.name.contains("wallet", ignoreCase = true) ||
                                        account.bank.equals("Wallet", ignoreCase = true) -> "Cash"
                                    else -> "Bank"
                                }
                                val selected = account.id in filterState.selectedAccountIds
                                FilterSheetChoiceChip(
                                    label = "${account.name} · $kindHint ($count)",
                                    selected = selected,
                                    isOled = isOled,
                                    testTag = "FilterAccount_${account.id}",
                                    onClick = {
                                        haptics.selection()
                                        onToggleAccount(account.id)
                                    },
                                )
                            }
                            if (nonCashCount > 0 || NON_CASH_ACCOUNT_FILTER_ID in filterState.selectedAccountIds) {
                                FilterSheetChoiceChip(
                                    label = "Non-cash / Adjustments ($nonCashCount)",
                                    selected = NON_CASH_ACCOUNT_FILTER_ID in filterState.selectedAccountIds,
                                    isOled = isOled,
                                    testTag = "FilterAccount_NonCash",
                                    onClick = {
                                        haptics.selection()
                                        onToggleAccount(NON_CASH_ACCOUNT_FILTER_ID)
                                    },
                                )
                            }
                        }
                    }
                }

                // Amount Range section
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Amount Range",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        SpendingAmountPreset.entries.forEach { preset ->
                            val selected = selectedPreset == preset && rangeValidation.isValid
                            FilterSheetChoiceChip(
                                label = preset.label,
                                selected = selected,
                                isOled = isOled,
                                testTag = "FilterAmountPreset_${preset.name}",
                                onClick = {
                                    haptics.selection()
                                    val r = preset.range
                                    minText = r.minimumPaise?.let(::formatPaiseInput).orEmpty()
                                    maxText = r.maximumPaise?.let(::formatPaiseInput).orEmpty()
                                    rangeValidation = validateCustomAmountRange(minText, maxText)
                                    onAmountRangeChange(r)
                                },
                            )
                        }
                    }

                    val updateCustom: (String, String) -> Unit = { newMin, newMax ->
                        minText = newMin
                        maxText = newMax
                        val validation = validateCustomAmountRange(newMin, newMax)
                        rangeValidation = validation
                        if (validation.isValid) {
                            onAmountRangeChange(validation.range)
                        }
                    }

                    rangeValidation.combinedError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.error,
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .testTag("FilterAmountValidationError"),
                        )
                    }

                    val customBounds: @Composable (Modifier) -> Unit = { fieldModifier ->
                        SpendTrackTonalTextField(
                            value = minText,
                            onValueChange = { updateCustom(it, maxText) },
                            label = "Minimum (₹)",
                            placeholder = "0",
                            isError = rangeValidation.minError != null || rangeValidation.rangeError != null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = fieldModifier.testTag("FilterMinAmountInput"),
                        )
                    }
                    val customMaxBound: @Composable (Modifier) -> Unit = { fieldModifier ->
                        SpendTrackTonalTextField(
                            value = maxText,
                            onValueChange = { updateCustom(minText, it) },
                            label = "Maximum (₹)",
                            placeholder = "Any",
                            isError = rangeValidation.maxError != null || rangeValidation.rangeError != null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = fieldModifier.testTag("FilterMaxAmountInput"),
                        )
                    }

                    if (fontScale >= 1.6f) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            customBounds(Modifier)
                            customMaxBound(Modifier)
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            customBounds(Modifier.weight(1f))
                            customMaxBound(Modifier.weight(1f))
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.4f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val hasSecondaryResettable = filterState.selectedAccountIds.isNotEmpty() || filterState.amountRange.isActive
                FilledTonalButton(
                    onClick = {
                        haptics.selection()
                        minText = ""
                        maxText = ""
                        rangeValidation = validateCustomAmountRange("", "")
                        onResetSecondaryFilters()
                    },
                    enabled = hasSecondaryResettable || !rangeValidation.isValid,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("SpendingFiltersReset"),
                ) {
                    Text("Reset", maxLines = 1, softWrap = false)
                }
                Button(
                    onClick = {
                        haptics.confirm()
                        onDismiss()
                    },
                    enabled = rangeValidation.isValid,
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("SpendingFiltersApply"),
                ) {
                    Text(
                        text = "Apply Filters ($matchingTransactionCount)",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterSheetChoiceChip(
    label: String,
    selected: Boolean,
    isOled: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleButton)
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = if (selected) colors.primaryContainer else colors.surfaceContainer,
            border = when {
                selected -> BorderStroke(1.dp, colors.primary.copy(alpha = 0.55f))
                isOled -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.35f))
                else -> null
            },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = colors.onPrimaryContainer,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
