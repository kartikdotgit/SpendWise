package com.spendtrack.app.ui.charts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalToggleButton
import androidx.compose.material3.FilledTonalToggleButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.ui.animation.ChartAnimationState
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.formatIndianMoney
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import java.time.LocalDate

@Composable
private fun PeriodStepperButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .then(
                if (enabled) {
                    Modifier.pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleIcon)
                } else {
                    Modifier
                }
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.size(32.dp),
            shape = CircleShape,
            color = containerColor,
            contentColor = contentColor,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private val TabularStyle = TextStyle(fontFeatureSettings = "tnum")

@Composable
private fun expressiveCategoryPalette(isDark: Boolean): List<Color> {
    val primary = MaterialTheme.colorScheme.primary
    return if (isDark) {
        listOf(
            primary,
            Color(0xFF7AD896),
            Color(0xFFFFB77C),
            Color(0xFFF28B82),
            Color(0xFFCBB6FF),
            Color(0xFF78D9EC),
            Color(0xFFFDD663),
            Color(0xFFF48FB1),
            Color(0xFFA5D6A7),
            Color(0xFF90CAF9),
        )
    } else {
        listOf(
            primary,
            Color(0xFF1E8E4E),
            Color(0xFFD96B16),
            Color(0xFFD93025),
            Color(0xFF6E45D2),
            Color(0xFF008394),
            Color(0xFFB06E00),
            Color(0xFFC2185B),
            Color(0xFF3E7B3A),
            Color(0xFF1967D2),
        )
    }
}

private fun resolveCategoryColor(
    colorIndex: Int,
    colorHex: String?,
    palette: List<Color>,
): Color {
    if (!colorHex.isNullOrBlank()) {
        val parsed = runCatching { Color(android.graphics.Color.parseColor(colorHex.trim())) }.getOrNull()
        if (parsed != null) return parsed
    }
    return palette[colorIndex.coerceAtLeast(0) % palette.size]
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AnalyticsScreen(
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    bottomContentPadding: androidx.compose.ui.unit.Dp,
    applyStatusBarPadding: Boolean = false,
    onSettings: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    onOpenCategoryInSpending: ((Long) -> Unit)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .then(if (applyStatusBarPadding) Modifier.statusBarsPadding() else Modifier)
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Analytics",
                subtitle = "Spending trends & category insights",
                titleStyle = MaterialTheme.typography.headlineMedium,
                onBack = onBack,
                trailingContent = if (onSettings != null) {
                    {
                        val settingsInteraction = remember { MutableInteractionSource() }
                        FilledTonalIconButton(
                            onClick = { haptics.selection(); onSettings() },
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            interactionSource = settingsInteraction,
                            modifier = Modifier
                                .size(44.dp)
                                .pressScale(settingsInteraction, targetScale = SpendTrackMotion.ScaleIcon),
                        ) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                        }
                    }
                } else null,
            )
        }
        item {
            SpendingAnalyticsCard(
                transactions = transactions,
                categories = categories,
                onApplyCategoryFilter = onOpenCategoryInSpending,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpendingAnalyticsCard(
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    modifier: Modifier = Modifier,
    onApplyCategoryFilter: ((Long) -> Unit)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    val hapticFeedback = LocalHapticFeedback.current
    var modeName by rememberSaveable { mutableStateOf(SpendingChartMode.EXPENSES.name) }
    var expensePeriodName by rememberSaveable { mutableStateOf(SpendingChartPeriod.WEEK.name) }
    var expenseOffset by rememberSaveable(expensePeriodName) { mutableIntStateOf(0) }
    var categoryPeriodName by rememberSaveable { mutableStateOf(SpendingChartPeriod.WEEK.name) }
    var categoryOffset by rememberSaveable(categoryPeriodName) { mutableIntStateOf(0) }
    var selectedExpenseIndex by remember(expensePeriodName, expenseOffset) { mutableStateOf<Int?>(null) }
    var selectedCategoryId by remember(
        modeName,
        expensePeriodName,
        expenseOffset,
        categoryPeriodName,
        categoryOffset,
    ) {
        mutableStateOf<Long?>(null)
    }
    var splitSideName by rememberSaveable { mutableStateOf(CategorySplitSide.EXPENSES.name) }
    var includeRoundOffs by rememberSaveable { mutableStateOf(true) }
    val hasRoundOffs = remember(transactions) { transactions.any { it.isSettlementRoundoff } }
    val effectiveIncludeRoundOffs = if (hasRoundOffs) includeRoundOffs else true

    val mode = runCatching { SpendingChartMode.valueOf(modeName) }.getOrDefault(SpendingChartMode.EXPENSES)
    val expensePeriod = runCatching { SpendingChartPeriod.valueOf(expensePeriodName) }.getOrDefault(SpendingChartPeriod.WEEK)
    val categoryPeriod = runCatching { SpendingChartPeriod.valueOf(categoryPeriodName) }.getOrDefault(SpendingChartPeriod.WEEK)
    val splitSide = runCatching { CategorySplitSide.valueOf(splitSideName) }.getOrDefault(CategorySplitSide.EXPENSES)

    val activePeriod = if (mode == SpendingChartMode.CATEGORIES) categoryPeriod else expensePeriod
    val activeOffset = if (mode == SpendingChartMode.CATEGORIES) categoryOffset else expenseOffset

    val today = remember { LocalDate.now() }
    val expenseAnalytics = remember(transactions, categories, expensePeriod, expenseOffset, today, effectiveIncludeRoundOffs) {
        SpendingChartsCalculator.computeAnalytics(
            transactions = transactions,
            categories = categories,
            period = expensePeriod,
            offset = expenseOffset,
            today = today,
            includeRoundOffs = effectiveIncludeRoundOffs,
        )
    }
    val categoryAnalytics = remember(transactions, categories, categoryPeriod, categoryOffset, today, effectiveIncludeRoundOffs) {
        SpendingChartsCalculator.computeCategoryDonutData(
            transactions = transactions,
            categories = categories,
            period = categoryPeriod,
            offset = categoryOffset,
            today = today,
            includeRoundOffs = effectiveIncludeRoundOffs,
        )
    }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val isTrueBlackOled = MaterialTheme.colorScheme.background.luminance() < 0.01f
    val palette = expressiveCategoryPalette(isDark)
    val reducedMotion = rememberReducedMotionEnabled()

    // When entering Categories mode while Expenses are empty and Income has data, auto-select Income once.
    LaunchedEffect(mode) {
        if (mode == SpendingChartMode.CATEGORIES &&
            categoryAnalytics.expenseTotalPaise == 0L &&
            categoryAnalytics.incomeTotalPaise > 0L &&
            splitSide == CategorySplitSide.EXPENSES
        ) {
            splitSideName = CategorySplitSide.INCOME.name
        }
    }

    val categoryModeSplits = if (splitSide == CategorySplitSide.INCOME) {
        categoryAnalytics.incomeSplits
    } else {
        categoryAnalytics.expenseSplits
    }
    val activeSplits = if (mode == SpendingChartMode.CATEGORIES) categoryModeSplits else emptyList()

    // Clear selectedCategoryId if the category no longer exists in the currently displayed split.
    LaunchedEffect(activeSplits) {
        if (selectedCategoryId != null && activeSplits.none { it.categoryId == selectedCategoryId }) {
            selectedCategoryId = null
        }
    }

    val activeHeaderTitle = if (mode == SpendingChartMode.CATEGORIES) {
        categoryAnalytics.headerTitle
    } else {
        expenseAnalytics.headerTitle
    }

    val colors = MaterialTheme.colorScheme
    val cardContainerColor = colors.surfaceContainer
    val cardBorder = if (isTrueBlackOled) {
        BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.28f))
    } else {
        null
    }
    val pillUnselectedBg = colors.surfaceContainerHigh
    val pillUnselectedText = colors.onSurfaceVariant
    val pillCheckedBg = colors.primaryContainer
    val pillCheckedText = colors.onPrimaryContainer

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
            ),
        shape = MaterialTheme.shapes.extraExtraLarge,
        colors = CardDefaults.cardColors(containerColor = cardContainerColor),
        border = cardBorder,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Primary Mode Switcher (Expenses | Categories) - M3 Expressive Connected Button Group
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                SpendingChartMode.entries.forEachIndexed { index, entry ->
                    val isSelected = mode == entry
                    val interactionSource = remember { MutableInteractionSource() }
                    FilledTonalToggleButton(
                        checked = isSelected,
                        onCheckedChange = { checked ->
                            if (checked && mode != entry) {
                                haptics.selection()
                                modeName = entry.name
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .pressScale(interactionSource, targetScale = 0.97f),
                        shapes = if (index == 0) {
                            ButtonGroupDefaults.connectedLeadingButtonShapes()
                        } else {
                            ButtonGroupDefaults.connectedTrailingButtonShapes()
                        },
                        colors = FilledTonalToggleButtonDefaults.colors(
                            containerColor = pillUnselectedBg,
                            contentColor = pillUnselectedText,
                            checkedContainerColor = pillCheckedBg,
                            checkedContentColor = pillCheckedText,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        interactionSource = interactionSource,
                    ) {
                        Icon(
                            imageVector = if (entry == SpendingChartMode.EXPENSES) {
                                Icons.AutoMirrored.Outlined.ShowChart
                            } else {
                                Icons.Outlined.DonutLarge
                            },
                            contentDescription = null,
                            modifier = Modifier.size(ToggleButtonDefaults.IconSize),
                        )
                        Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
                        Text(
                            text = entry.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // 2. Period Navigation Header (< Month / FY / 5-FY Range >)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedContent(
                        targetState = activeHeaderTitle,
                        transitionSpec = { SpendTrackMotion.numberTransition(reducedMotion) },
                        label = "SpendingPeriodHeaderTitle",
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    ) { titleText ->
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PeriodStepperButton(
                            icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "Previous",
                            enabled = true,
                            containerColor = pillUnselectedBg,
                            contentColor = colors.onSurfaceVariant,
                            onClick = {
                                haptics.click()
                                if (mode == SpendingChartMode.CATEGORIES) categoryOffset-- else expenseOffset--
                            },
                        )
                        PeriodStepperButton(
                            icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Next",
                            enabled = activeOffset < 0,
                            containerColor = if (activeOffset < 0) pillUnselectedBg else pillUnselectedBg.copy(alpha = 0.45f),
                            contentColor = if (activeOffset < 0) colors.onSurfaceVariant else pillUnselectedText.copy(alpha = 0.35f),
                            onClick = {
                                haptics.click()
                                if (mode == SpendingChartMode.CATEGORIES) categoryOffset++ else expenseOffset++
                            },
                        )
                    }
                }
                if (hasRoundOffs) {
                    FilterChip(
                        selected = !includeRoundOffs,
                        onClick = {
                            haptics.selection()
                            includeRoundOffs = !includeRoundOffs
                        },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = pillUnselectedBg,
                            labelColor = pillUnselectedText,
                            selectedContainerColor = pillCheckedBg,
                            selectedLabelColor = pillCheckedText,
                        ),
                        border = null,
                        label = {
                            Text(
                                text = if (includeRoundOffs) "Incl. round-offs" else "Excl. round-offs",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                    )
                }
            }

            // 3. Active Mode Content (Expenses Smooth Line-Area Chart vs Category Breakdown Donut Chart)
            AnimatedContent(
                targetState = mode,
                transitionSpec = {
                    if (reducedMotion) {
                        SpendTrackMotion.reducedFadeTransition()
                    } else {
                        val enter = fadeIn(
                            animationSpec = tween(180, easing = SpendTrackMotion.EaseOut),
                        ) + scaleIn(
                            initialScale = 0.96f,
                            animationSpec = tween(180, easing = SpendTrackMotion.EaseOut),
                        )
                        val exit = fadeOut(
                            animationSpec = tween(120, easing = SpendTrackMotion.EaseOut),
                        ) + scaleOut(
                            targetScale = 0.98f,
                            animationSpec = tween(120, easing = SpendTrackMotion.EaseOut),
                        )
                        enter togetherWith exit
                    }
                },
                label = "SpendingChartModeTransition",
            ) { currentMode ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (currentMode) {
                        SpendingChartMode.EXPENSES -> {
                            val buckets = expenseAnalytics.buckets
                            val validIdx = selectedExpenseIndex?.takeIf { it in buckets.indices }
                            val selectedBucket = validIdx?.let { buckets[it] }
                            val displayAmount = selectedBucket?.expensePaise ?: expenseAnalytics.totalExpensePaise

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                AnimatedContent(
                                    targetState = formatIndianMoney(displayAmount),
                                    transitionSpec = { SpendTrackMotion.numberTransition(reducedMotion) },
                                    label = "SpendingPeriodTotalAmount",
                                ) { targetMoney ->
                                    Text(
                                        text = targetMoney,
                                        style = MaterialTheme.typography.titleLarge.merge(TabularStyle),
                                        fontWeight = FontWeight.Bold,
                                        color = colors.onSurface,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                if (selectedBucket != null) {
                                    Surface(
                                        onClick = {
                                            haptics.selection()
                                            selectedExpenseIndex = null
                                        },
                                        shape = RoundedCornerShape(100),
                                        color = colors.secondaryContainer,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = selectedBucket.fullLabel,
                                                style = MaterialTheme.typography.labelSmall.merge(TabularStyle),
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.onSecondaryContainer,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            Icon(
                                                imageVector = Icons.Outlined.Close,
                                                contentDescription = "Reset selection",
                                                tint = colors.onSecondaryContainer,
                                                modifier = Modifier.size(12.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            val shouldAnimateExpenses = remember(reducedMotion) {
                                !reducedMotion && ChartAnimationState.shouldAnimate("SpendingExpensesChart")
                            }
                            val values = remember(buckets) { buckets.map { it.expensePaise } }
                            val xLabels = remember(buckets) { buckets.map { it.label } }
                            val anchorIdx = remember(buckets) {
                                buckets.indexOfFirst { it.isAnchor }.takeIf { it >= 0 }
                            }
                            val animKey = remember(expensePeriod, expenseAnalytics.headerTitle, expenseAnalytics.totalExpensePaise) {
                                "$expensePeriod-${expenseAnalytics.headerTitle}-${expenseAnalytics.totalExpensePaise}"
                            }

                            SmoothLineAreaChart(
                                values = values,
                                xLabels = xLabels,
                                maxValuePaise = expenseAnalytics.maxExpenseValue,
                                selectedIndex = validIdx,
                                anchorIndex = anchorIdx,
                                onTapIndex = { clicked ->
                                    selectedExpenseIndex = if (selectedExpenseIndex == clicked) null else clicked
                                },
                                onScrubIndex = { scrubbed ->
                                    selectedExpenseIndex = scrubbed
                                },
                                shouldAnimateEntrance = shouldAnimateExpenses,
                                entranceAnimKey = animKey,
                                reducedMotion = reducedMotion,
                                chartHeight = 152.dp,
                            )
                        }

                        SpendingChartMode.CATEGORIES -> {
                            CategoryBreakdownDonutSection(
                                splitSide = splitSide,
                                splits = categoryModeSplits,
                                totalAmountPaise = if (splitSide == CategorySplitSide.INCOME) {
                                    categoryAnalytics.incomeTotalPaise
                                } else {
                                    categoryAnalytics.expenseTotalPaise
                                },
                                scopeLabel = categoryAnalytics.headerTitle,
                                compactScopeLabel = categoryAnalytics.compactPillLabel,
                                isBucketScoped = false,
                                onClearBucketScope = {},
                                selectedCategoryId = selectedCategoryId,
                                onToggleCategory = { catId ->
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedCategoryId = if (selectedCategoryId == catId) null else catId
                                },
                                onClearCategory = {
                                    if (selectedCategoryId != null) {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedCategoryId = null
                                    }
                                },
                                palette = palette,
                                onApplyCategoryFilter = onApplyCategoryFilter,
                                reducedMotion = reducedMotion,
                            )
                        }
                    }
                }
            }

            // 4. Period Selector (Week | Month | Year) - M3 Expressive Connected Button Group
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                val periods = SpendingChartPeriod.entries
                periods.forEachIndexed { index, entry ->
                    val isSelected = activePeriod == entry
                    val interactionSource = remember { MutableInteractionSource() }
                    FilledTonalToggleButton(
                        checked = isSelected,
                        onCheckedChange = { checked ->
                            if (checked && activePeriod != entry) {
                                haptics.selection()
                                if (mode == SpendingChartMode.CATEGORIES) {
                                    categoryPeriodName = entry.name
                                } else {
                                    expensePeriodName = entry.name
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .pressScale(interactionSource, targetScale = 0.97f),
                        shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            periods.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        colors = FilledTonalToggleButtonDefaults.colors(
                            containerColor = pillUnselectedBg,
                            contentColor = pillUnselectedText,
                            checkedContainerColor = pillCheckedBg,
                            checkedContentColor = pillCheckedText,
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        interactionSource = interactionSource,
                    ) {
                        Text(
                            text = entry.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (mode == SpendingChartMode.CATEGORIES) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                )

                // 5. Category Breakdown List & Bottom Expense/Income Toggle (exclusive to Categories tab)
                CategoriesSplitSection(
                    splitSide = splitSide,
                    onSplitSideChange = { newSide ->
                        if (splitSide != newSide) {
                            haptics.selection()
                            splitSideName = newSide.name
                            selectedCategoryId = null
                        }
                    },
                    expenseTotalPaise = categoryAnalytics.expenseTotalPaise,
                    incomeTotalPaise = categoryAnalytics.incomeTotalPaise,
                    scopeLabel = categoryAnalytics.headerTitle,
                    splits = categoryModeSplits,
                    selectedCategoryId = selectedCategoryId,
                    onToggleCategory = { catId ->
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        selectedCategoryId = if (selectedCategoryId == catId) null else catId
                    },
                    palette = palette,
                    reducedMotion = reducedMotion,
                )
            }
        }
    }
}

private data class DonutCenterReadoutState(
    val selectedItem: CategorySplitItem?,
    val selectedColor: Color?,
    val totalAmountPaise: Long,
    val splitSide: CategorySplitSide,
    val scopeLabel: String,
    val compactScopeLabel: String = scopeLabel,
)

private fun buildSquircleSectorPath(geom: SquircleSectorGeometry): Path {
    val outerRect = Rect(
        left = geom.centerX - geom.outerRadius,
        top = geom.centerY - geom.outerRadius,
        right = geom.centerX + geom.outerRadius,
        bottom = geom.centerY + geom.outerRadius,
    )
    val innerRect = Rect(
        left = geom.centerX - geom.innerRadius,
        top = geom.centerY - geom.innerRadius,
        right = geom.centerX + geom.innerRadius,
        bottom = geom.centerY + geom.innerRadius,
    )
    return Path().apply {
        moveTo(geom.pStartWallOuter.x, geom.pStartWallOuter.y)
        quadraticTo(
            geom.pOuterStart.x,
            geom.pOuterStart.y,
            geom.pOuterArcStart.x,
            geom.pOuterArcStart.y,
        )
        arcTo(
            rect = outerRect,
            startAngleDegrees = geom.outerStartDeg + geom.outerCornerDeg,
            sweepAngleDegrees = geom.outerMidSweepDeg,
            forceMoveTo = false,
        )
        quadraticTo(
            geom.pOuterEnd.x,
            geom.pOuterEnd.y,
            geom.pEndWallOuter.x,
            geom.pEndWallOuter.y,
        )
        lineTo(geom.pEndWallInner.x, geom.pEndWallInner.y)
        quadraticTo(
            geom.pInnerEnd.x,
            geom.pInnerEnd.y,
            geom.pInnerArcEnd.x,
            geom.pInnerArcEnd.y,
        )
        arcTo(
            rect = innerRect,
            startAngleDegrees = geom.innerEndDeg - geom.innerCornerDeg,
            sweepAngleDegrees = -geom.innerMidSweepDeg,
            forceMoveTo = false,
        )
        quadraticTo(
            geom.pInnerStart.x,
            geom.pInnerStart.y,
            geom.pStartWallInner.x,
            geom.pStartWallInner.y,
        )
        close()
    }
}

@Composable
private fun CategoryBreakdownDonutSection(
    splitSide: CategorySplitSide,
    splits: List<CategorySplitItem>,
    totalAmountPaise: Long,
    scopeLabel: String,
    compactScopeLabel: String = scopeLabel,
    isBucketScoped: Boolean,
    onClearBucketScope: () -> Unit,
    selectedCategoryId: Long?,
    onToggleCategory: (Long) -> Unit,
    onClearCategory: () -> Unit,
    palette: List<Color>,
    onApplyCategoryFilter: ((Long) -> Unit)?,
    reducedMotion: Boolean = rememberReducedMotionEnabled(),
) {
    val density = LocalDensity.current
    val canvasSizeDp = 232.dp
    val ringThicknessDp = 24.dp
    val radialGapDp = 2.5.dp
    val cornerRadiusDp = 5.dp
    val activeScale = 1.035f
    val safetyMarginDp = 12.dp

    val canvasSizePx = with(density) { canvasSizeDp.toPx() }
    val thicknessPx = with(density) { ringThicknessDp.toPx() }
    val gapPx = with(density) { radialGapDp.toPx() }
    val safetyMarginPx = with(density) { safetyMarginDp.toPx() }
    val baseOuterRadiusPx = (canvasSizePx / 2f) - safetyMarginPx
    val baseInnerRadiusPx = (baseOuterRadiusPx - thicknessPx).coerceAtLeast(1f)

    val isEmptyState = splits.isEmpty() || totalAmountPaise <= 0L
    val arcs = remember(splits, totalAmountPaise, baseInnerRadiusPx, gapPx) {
        if (isEmptyState) emptyList()
        else computeSquircleDonutArcs(
            splits = splits,
            innerRadiusPx = baseInnerRadiusPx,
            gapPx = gapPx,
        )
    }

    val selectedItem = selectedCategoryId?.let { id -> splits.find { it.categoryId == id } }
    val selectedColor = selectedItem?.let { resolveCategoryColor(it.colorIndex, it.colorHex, palette) }
    val dominantSliceColor = arcs.firstOrNull()?.let { resolveCategoryColor(it.item.colorIndex, it.item.colorHex, palette) }

    val wellTopColor = MaterialTheme.colorScheme.surfaceContainerLow
    val wellBottomColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val wellBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)
    val ambientTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.22f)
    val emptyTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.52f)
    val animatedHaloTint by animateColorAsState(
        targetValue = selectedColor ?: dominantSliceColor ?: MaterialTheme.colorScheme.primary,
        animationSpec = tween(
            durationMillis = if (reducedMotion) SpendTrackMotion.DurationPress else 160,
            easing = SpendTrackMotion.EaseOut,
        ),
        label = "DonutAmbientHaloTint",
    )

    val shouldAnimate = remember(reducedMotion) {
        !reducedMotion && ChartAnimationState.shouldAnimate("SpendingDonutChart")
    }
    val sweepAnimatable = remember(reducedMotion) { Animatable(if (shouldAnimate) 0f else 1f) }
    val donutKey = remember(splitSide, scopeLabel, totalAmountPaise, splits.size) {
        "$splitSide-$scopeLabel-$totalAmountPaise-${splits.size}"
    }
    LaunchedEffect(donutKey, isEmptyState) {
        if (!isEmptyState && shouldAnimate && sweepAnimatable.value < 1f) {
            sweepAnimatable.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = SpendTrackMotion.DurationChart + 40,
                    easing = SpendTrackMotion.EaseOut,
                ),
            )
        }
    }
    val sweepProgress = if (isEmptyState) 1f else sweepAnimatable.value

    val sliceVisuals = arcs.map { arc ->
        key(arc.item.categoryId) {
            val isSelected = selectedCategoryId == arc.item.categoryId
            val isDimmed = selectedCategoryId != null && !isSelected
            val animatedScale by animateFloatAsState(
                targetValue = if (isSelected) activeScale else 1f,
                animationSpec = if (reducedMotion) snap() else spring(
                    dampingRatio = 0.85f,
                    stiffness = 550f,
                ),
                label = "DonutSliceScale_${arc.item.categoryId}",
            )
            val animatedAlpha by animateFloatAsState(
                targetValue = if (isDimmed) 0.38f else 1f,
                animationSpec = tween(
                    durationMillis = if (reducedMotion) SpendTrackMotion.DurationPress else 160,
                    easing = SpendTrackMotion.EaseOut,
                ),
                label = "DonutSliceAlpha_${arc.item.categoryId}",
            )
            val baseColor = resolveCategoryColor(arc.item.colorIndex, arc.item.colorHex, palette)
            Triple(arc, animatedScale, animatedAlpha to baseColor)
        }
    }

    val currentArcs by rememberUpdatedState(arcs)
    val currentOnToggleCategory by rememberUpdatedState(onToggleCategory)
    val currentOnClearCategory by rememberUpdatedState(onClearCategory)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Heading & Quick Action Chips ("Category Breakdown" + Filter / All Period)
        CategoryHeaderRow(
            title = "Category Breakdown",
            subtitle = "${splitSide.label} · $scopeLabel",
            selectedCategoryId = selectedCategoryId,
            isBucketScoped = isBucketScoped,
            onClearBucketScope = onClearBucketScope,
            onApplyCategoryFilter = onApplyCategoryFilter,
            reducedMotion = reducedMotion,
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier.size(canvasSizeDp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(
                    modifier = Modifier
                        .size(canvasSizeDp)
                        .pointerInput(Unit) {
                            detectTapGestures { tapOffset ->
                                val activeArcs = currentArcs
                                if (activeArcs.isEmpty()) return@detectTapGestures
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val thickness = ringThicknessDp.toPx()
                                val margin = safetyMarginDp.toPx()
                                val rOuter = (minOf(size.width, size.height) / 2f) - margin
                                val rInner = (rOuter - thickness).coerceAtLeast(1f)
                                val innerBound = (rInner - 4.dp.toPx()).coerceAtLeast(0f)
                                val outerBound = rOuter * activeScale + 6.dp.toPx()

                                when (
                                    val hit = hitTestDonutRing(
                                        tapX = tapOffset.x,
                                        tapY = tapOffset.y,
                                        centerX = cx,
                                        centerY = cy,
                                        innerRadiusPx = innerBound,
                                        outerRadiusPx = outerBound,
                                        arcs = activeArcs,
                                    )
                                ) {
                                    DonutHitResult.CenterWell -> currentOnClearCategory()
                                    is DonutHitResult.Slice -> currentOnToggleCategory(hit.categoryId)
                                    DonutHitResult.Outside -> Unit
                                }
                            }
                        },
                ) {
                    val thickness = ringThicknessDp.toPx()
                    val gap = radialGapDp.toPx()
                    val cornerRadius = cornerRadiusDp.toPx()
                    val margin = safetyMarginDp.toPx()
                    val rOuterBase = (minOf(size.width, size.height) / 2f) - margin
                    val rInnerBase = rOuterBase - thickness
                    if (rInnerBase <= 0f) return@Canvas

                    val rMidBase = rInnerBase + thickness / 2f
                    val center = Offset(size.width / 2f, size.height / 2f)

                    // Soft 9% ambient radial halo behind the ring / active slice
                    if (sliceVisuals.isNotEmpty()) {
                        val haloOuterRadius = (rOuterBase * activeScale + 8.dp.toPx())
                            .coerceAtMost(minOf(size.width, size.height) / 2f)
                        val haloAlpha = (0.09f * sweepProgress).coerceIn(0f, 0.09f)
                        if (haloOuterRadius > rInnerBase && haloAlpha > 0f) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    0f to Color.Transparent,
                                    ((rInnerBase * 0.85f) / haloOuterRadius).coerceIn(0f, 0.88f) to animatedHaloTint.copy(alpha = haloAlpha * 0.45f),
                                    (rMidBase / haloOuterRadius).coerceIn(0f, 0.94f) to animatedHaloTint.copy(alpha = haloAlpha),
                                    1f to Color.Transparent,
                                    center = center,
                                    radius = haloOuterRadius,
                                ),
                                radius = haloOuterRadius,
                                center = center,
                            )
                        }
                    }

                    // Recessed tonal circular dish inside the donut hole with hairline border
                    val wellRadius = (rInnerBase - 3.dp.toPx()).coerceAtLeast(1f)
                    drawCircle(
                        brush = Brush.verticalGradient(
                            colors = listOf(wellTopColor, wellBottomColor),
                            startY = center.y - wellRadius,
                            endY = center.y + wellRadius,
                        ),
                        radius = wellRadius,
                        center = center,
                    )
                    drawCircle(
                        color = wellBorderColor,
                        radius = wellRadius,
                        center = center,
                        style = Stroke(width = 1.dp.toPx()),
                    )

                    // Subtle ambient track behind the squircle sectors
                    drawCircle(
                        color = ambientTrackColor,
                        radius = rMidBase,
                        center = center,
                        style = Stroke(width = thickness),
                    )

                    if (sliceVisuals.isEmpty()) {
                        // Calm tonal track ring for zero-expense / empty state
                        drawCircle(
                            color = emptyTrackColor,
                            radius = rMidBase,
                            center = center,
                            style = Stroke(width = thickness),
                        )
                    } else {
                        val totalAnimatedDeg = 360f * sweepProgress
                        val orderedSlices = sliceVisuals.sortedBy { (arc, _, _) ->
                            if (arc.item.categoryId == selectedCategoryId) 1 else 0
                        }
                        val sliceCount = orderedSlices.size
                        orderedSlices.forEach { (arc, sliceScale, alphaAndColor) ->
                            val (alpha, baseColor) = alphaAndColor
                            val visibleSlotSweep = if (sweepProgress >= 0.999f) {
                                arc.sweepDeg
                            } else {
                                (totalAnimatedDeg - arc.startDeg).coerceIn(0f, arc.sweepDeg)
                            }
                            if (visibleSlotSweep <= 0.1f) return@forEach

                            val sliceColor = baseColor.copy(alpha = alpha)
                            withTransform({
                                scale(scaleX = sliceScale, scaleY = sliceScale, pivot = center)
                            }) {
                                if (sliceCount == 1 && visibleSlotSweep >= 359.99f) {
                                    drawCircle(
                                        color = sliceColor,
                                        radius = rInnerBase + thickness / 2f,
                                        center = center,
                                        style = Stroke(width = thickness),
                                    )
                                } else {
                                    val sectorGeom = computeSquircleSectorGeometry(
                                        arc = arc,
                                        sliceCount = sliceCount,
                                        centerX = center.x,
                                        centerY = center.y,
                                        innerRadius = rInnerBase,
                                        outerRadius = rOuterBase,
                                        gapPx = gap,
                                        cornerRadiusPx = cornerRadius,
                                        visibleSlotSweepDeg = visibleSlotSweep,
                                    ) ?: return@withTransform
                                    val path = buildSquircleSectorPath(sectorGeom)
                                    drawPath(
                                        path = path,
                                        color = sliceColor,
                                        style = Fill,
                                    )
                                }
                            }
                        }
                    }
                }

                // Bidirectional Interactive Center Readout inside the ring well
                val centerState = DonutCenterReadoutState(
                    selectedItem = selectedItem,
                    selectedColor = selectedColor,
                    totalAmountPaise = if (isEmptyState) 0L else totalAmountPaise,
                    splitSide = splitSide,
                    scopeLabel = scopeLabel,
                    compactScopeLabel = compactScopeLabel,
                )
                AnimatedContent(
                    targetState = centerState,
                    transitionSpec = {
                        if (reducedMotion) {
                            SpendTrackMotion.reducedFadeTransition()
                        } else {
                            (
                                fadeIn(tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut)) +
                                    scaleIn(
                                        initialScale = 0.94f,
                                        animationSpec = tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
                                    )
                                ) togetherWith (
                                fadeOut(tween(SpendTrackMotion.DurationExit, easing = SpendTrackMotion.EaseOut)) +
                                    scaleOut(
                                        targetScale = 0.96f,
                                        animationSpec = tween(SpendTrackMotion.DurationExit, easing = SpendTrackMotion.EaseOut),
                                    )
                                )
                        }
                    },
                    contentAlignment = Alignment.Center,
                    label = "DonutCenterMorph",
                ) { state ->
                    val item = state.selectedItem
                    val itemColor = state.selectedColor
                    val displayAmountStr = formatIndianMoney(item?.amountPaise ?: state.totalAmountPaise)
                    Column(
                        modifier = Modifier
                            .widthIn(max = 144.dp)
                            .padding(horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (item != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (itemColor != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(itemColor),
                                    )
                                }
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        } else {
                            Text(
                                text = "Total ${state.splitSide.label}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }

                        Text(
                            text = displayAmountStr,
                            style = (
                                if (displayAmountStr.length > 10) {
                                    MaterialTheme.typography.titleSmall
                                } else {
                                    MaterialTheme.typography.titleMedium
                                }
                                ).merge(TabularStyle),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            textAlign = TextAlign.Center,
                        )

                        if (item != null) {
                            val badgeTint = itemColor ?: MaterialTheme.colorScheme.primary
                            Surface(
                                shape = CircleShape,
                                color = badgeTint.copy(alpha = 0.16f),
                            ) {
                                Text(
                                    text = "${item.percentageFormatted} of total",
                                    style = MaterialTheme.typography.labelSmall.merge(TabularStyle),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = state.compactScopeLabel,
                                    style = MaterialTheme.typography.labelSmall.merge(TabularStyle).copy(
                                        letterSpacing = 0.1.sp,
                                    ),
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryHeaderRow(
    title: String,
    subtitle: String,
    selectedCategoryId: Long?,
    isBucketScoped: Boolean,
    onClearBucketScope: () -> Unit,
    onApplyCategoryFilter: ((Long) -> Unit)?,
    reducedMotion: Boolean = false,
) {
    val haptics = rememberSpendTrackHaptics()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedVisibility(
                visible = selectedCategoryId != null && onApplyCategoryFilter != null,
                enter = if (reducedMotion) {
                    fadeIn(tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut))
                } else {
                    fadeIn(tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut)) +
                        scaleIn(initialScale = 0.94f, animationSpec = tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut))
                },
                exit = if (reducedMotion) {
                    fadeOut(tween(SpendTrackMotion.DurationExit, easing = SpendTrackMotion.EaseOut))
                } else {
                    fadeOut(tween(SpendTrackMotion.DurationExit, easing = SpendTrackMotion.EaseOut)) +
                        scaleOut(targetScale = 0.96f, animationSpec = tween(SpendTrackMotion.DurationExit, easing = SpendTrackMotion.EaseOut))
                },
            ) {
                val filterInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = {
                        selectedCategoryId?.let { catId ->
                            if (catId > 0L) {
                                haptics.selection()
                                onApplyCategoryFilter?.invoke(catId)
                            }
                        }
                    },
                    enabled = (selectedCategoryId ?: -1L) > 0L,
                    interactionSource = filterInteraction,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.pressScale(filterInteraction, targetScale = 0.96f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FilterList,
                            contentDescription = "Filter transactions",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Filter",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = isBucketScoped,
                enter = if (reducedMotion) {
                    fadeIn(tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut))
                } else {
                    fadeIn(tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut)) +
                        scaleIn(initialScale = 0.94f, animationSpec = tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut))
                },
                exit = if (reducedMotion) {
                    fadeOut(tween(SpendTrackMotion.DurationExit, easing = SpendTrackMotion.EaseOut))
                } else {
                    fadeOut(tween(SpendTrackMotion.DurationExit, easing = SpendTrackMotion.EaseOut)) +
                        scaleOut(targetScale = 0.96f, animationSpec = tween(SpendTrackMotion.DurationExit, easing = SpendTrackMotion.EaseOut))
                },
            ) {
                val clearInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = onClearBucketScope,
                    interactionSource = clearInteraction,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.pressScale(clearInteraction, targetScale = 0.96f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "All Period",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Clear bucket selection",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CategoriesSplitSection(
    splitSide: CategorySplitSide,
    onSplitSideChange: (CategorySplitSide) -> Unit,
    expenseTotalPaise: Long,
    incomeTotalPaise: Long,
    scopeLabel: String,
    splits: List<CategorySplitItem>,
    selectedCategoryId: Long?,
    onToggleCategory: (Long) -> Unit,
    palette: List<Color>,
    reducedMotion: Boolean = rememberReducedMotionEnabled(),
) {
    val haptics = rememberSpendTrackHaptics()
    var showAll by rememberSaveable(splitSide) { mutableStateOf(false) }

    // Ensure a category selected via the donut ring is always visible in the breakdown rows below.
    LaunchedEffect(selectedCategoryId, splits) {
        if (selectedCategoryId != null && !showAll && splits.size > 5) {
            val selectedIndex = splits.indexOfFirst { it.categoryId == selectedCategoryId }
            if (selectedIndex >= 5) {
                showAll = true
            }
        }
    }

    val activeTotalPaise = if (splitSide == CategorySplitSide.INCOME) incomeTotalPaise else expenseTotalPaise

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (splits.isEmpty() || activeTotalPaise <= 0L) {
            Text(
                text = "No ${splitSide.label.lowercase()} recorded for $scopeLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
            )
        } else {
            val displayedSplits = if (showAll || splits.size <= 5) splits else splits.take(5)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                displayedSplits.forEach { item ->
                    val color = resolveCategoryColor(item.colorIndex, item.colorHex, palette)
                    val isSelected = selectedCategoryId == item.categoryId
                    val isDimmed = selectedCategoryId != null && !isSelected

                    CategorySplitRow(
                        item = item,
                        color = color,
                        totalAmountPaise = activeTotalPaise,
                        isSelected = isSelected,
                        isDimmed = isDimmed,
                        reducedMotion = reducedMotion,
                        onClick = { onToggleCategory(item.categoryId) },
                    )
                }
            }

            if (splits.size > 5) {
                val expandInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = { haptics.selection(); showAll = !showAll },
                    interactionSource = expandInteraction,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressScale(expandInteraction, targetScale = 0.98f),
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (showAll) "Show fewer" else "Show all ${splits.size} categories",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = if (showAll) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        // Bottom toggle to switch between Expense and Income category splits
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            CategorySplitSide.entries.forEachIndexed { index, side ->
                val isSelected = splitSide == side
                val sideTotal = if (side == CategorySplitSide.EXPENSES) expenseTotalPaise else incomeTotalPaise
                val interactionSource = remember { MutableInteractionSource() }
                FilledTonalToggleButton(
                    checked = isSelected,
                    onCheckedChange = { checked ->
                        if (checked) onSplitSideChange(side)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .pressScale(interactionSource, targetScale = 0.97f),
                    shapes = if (index == 0) {
                        ButtonGroupDefaults.connectedLeadingButtonShapes()
                    } else {
                        ButtonGroupDefaults.connectedTrailingButtonShapes()
                    },
                    colors = FilledTonalToggleButtonDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    interactionSource = interactionSource,
                ) {
                    Text(
                        text = "${side.label} · ${SpendingChartsCalculator.formatCompactAxisMoney(sideTotal)}",
                        style = MaterialTheme.typography.labelMedium.merge(TabularStyle),
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun CategorySplitRow(
    item: CategorySplitItem,
    color: Color,
    totalAmountPaise: Long,
    isSelected: Boolean,
    isDimmed: Boolean,
    reducedMotion: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val rowBg by animateColorAsState(
        targetValue = if (isSelected) color.copy(alpha = 0.11f) else Color.Transparent,
        animationSpec = tween(
            durationMillis = if (reducedMotion) SpendTrackMotion.DurationPress else SpendTrackMotion.DurationFast,
            easing = SpendTrackMotion.EaseOut,
        ),
        label = "CategoryRowBg_${item.categoryId}",
    )
    val rowAlpha by animateFloatAsState(
        targetValue = if (isDimmed) 0.42f else 1.0f,
        animationSpec = tween(
            durationMillis = if (reducedMotion) SpendTrackMotion.DurationPress else SpendTrackMotion.DurationFast,
            easing = SpendTrackMotion.EaseOut,
        ),
        label = "CategoryRowAlpha_${item.categoryId}",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) color.copy(alpha = 0.38f) else Color.Transparent,
        animationSpec = tween(
            durationMillis = if (reducedMotion) SpendTrackMotion.DurationPress else SpendTrackMotion.DurationFast,
            easing = SpendTrackMotion.EaseOut,
        ),
        label = "CategoryRowBorder_${item.categoryId}",
    )
    val targetFraction = if (totalAmountPaise > 0L && item.amountPaise > 0L) {
        (item.amountPaise.toDouble() / totalAmountPaise.toDouble()).toFloat().coerceIn(0.02f, 1f)
    } else {
        0f
    }
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (reducedMotion) snap() else tween(SpendTrackMotion.DurationChart, easing = SpendTrackMotion.EaseOut),
        label = "CategoryRowProgress_${item.categoryId}",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = rowAlpha }
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleRow)
            .clip(RoundedCornerShape(16.dp))
            .background(rowBg)
            .border(width = 1.5.dp, color = borderColor, shape = RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = CircleShape,
                color = if (isSelected) color.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    text = item.percentageFormatted,
                    style = MaterialTheme.typography.labelSmall.merge(TabularStyle),
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Text(
                text = formatIndianMoney(item.amountPaise),
                style = MaterialTheme.typography.labelLarge.merge(TabularStyle),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp),
        ) {
            if (size.width <= 0f || size.height <= 0f) return@Canvas
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(
                color = color.copy(alpha = 0.16f),
                cornerRadius = radius,
            )
            val fillWidth = (size.width * animatedFraction).coerceIn(0f, size.width)
            if (fillWidth > 0f) {
                drawRoundRect(
                    color = color,
                    size = Size(fillWidth, size.height),
                    cornerRadius = radius,
                )
            }
        }
    }
}
