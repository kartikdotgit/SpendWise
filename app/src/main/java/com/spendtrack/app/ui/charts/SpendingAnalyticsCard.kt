package com.spendtrack.app.ui.charts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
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
import com.spendtrack.app.ui.formatIndianMoney
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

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
fun SpendingAnalyticsCard(
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    modifier: Modifier = Modifier,
    onApplyCategoryFilter: ((Long) -> Unit)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    var modeName by rememberSaveable { mutableStateOf(SpendingChartMode.EXPENSES.name) }
    var expensePeriodName by rememberSaveable { mutableStateOf(SpendingChartPeriod.WEEK.name) }
    var expenseOffset by rememberSaveable(expensePeriodName) { mutableIntStateOf(0) }
    var categoryPeriodName by rememberSaveable { mutableStateOf(SpendingChartPeriod.WEEK.name) }
    var categoryOffset by rememberSaveable(categoryPeriodName) { mutableIntStateOf(0) }
    var selectedBucketIndex by remember(expensePeriodName, expenseOffset) { mutableStateOf<Int?>(null) }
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

    val mode = runCatching { SpendingChartMode.valueOf(modeName) }.getOrDefault(SpendingChartMode.EXPENSES)
    val expensePeriod = runCatching { SpendingChartPeriod.valueOf(expensePeriodName) }.getOrDefault(SpendingChartPeriod.WEEK)
    val categoryPeriod = runCatching { SpendingChartPeriod.valueOf(categoryPeriodName) }.getOrDefault(SpendingChartPeriod.WEEK)
    val splitSide = runCatching { CategorySplitSide.valueOf(splitSideName) }.getOrDefault(CategorySplitSide.EXPENSES)

    val activePeriod = if (mode == SpendingChartMode.CATEGORIES) categoryPeriod else expensePeriod
    val activeOffset = if (mode == SpendingChartMode.CATEGORIES) categoryOffset else expenseOffset

    val today = remember { LocalDate.now() }
    val analytics = remember(transactions, categories, expensePeriod, expenseOffset, today) {
        SpendingChartsCalculator.computeAnalytics(
            transactions = transactions,
            categories = categories,
            period = expensePeriod,
            offset = expenseOffset,
            today = today,
        )
    }
    val categoryAnalytics = remember(transactions, categories, categoryPeriod, categoryOffset, today) {
        SpendingChartsCalculator.computeCategoryDonutData(
            transactions = transactions,
            categories = categories,
            period = categoryPeriod,
            offset = categoryOffset,
            today = today,
        )
    }

    val buckets = analytics.buckets
    val selectedBucket = selectedBucketIndex?.let { if (it in buckets.indices) buckets[it] else null }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val palette = expressiveCategoryPalette(isDark)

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

    val expenseModeSplits = remember(selectedBucket, transactions, categories, analytics) {
        if (selectedBucket != null) {
            SpendingChartsCalculator.computeCategorySplitsForRange(
                transactions = transactions,
                categories = categories,
                startEpochDay = selectedBucket.startEpochDay,
                endEpochDay = selectedBucket.endEpochDay,
                isIncome = false,
                colorAssignment = analytics.expenseColorAssignment,
            )
        } else {
            analytics.expenseCategorySplits
        }
    }
    val categoryModeSplits = if (splitSide == CategorySplitSide.INCOME) {
        categoryAnalytics.incomeSplits
    } else {
        categoryAnalytics.expenseSplits
    }
    val activeSplits = if (mode == SpendingChartMode.CATEGORIES) categoryModeSplits else expenseModeSplits

    // Clear selectedCategoryId if the category no longer exists in the currently displayed split.
    LaunchedEffect(activeSplits) {
        if (selectedCategoryId != null && activeSplits.none { it.categoryId == selectedCategoryId }) {
            selectedCategoryId = null
        }
    }

    val activeHeaderTitle = if (mode == SpendingChartMode.CATEGORIES) {
        categoryAnalytics.headerTitle
    } else {
        analytics.headerTitle
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()),
        shape = MaterialTheme.shapes.extraExtraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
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
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        interactionSource = interactionSource,
                    ) {
                        Icon(
                            imageVector = if (entry == SpendingChartMode.EXPENSES) {
                                Icons.Rounded.BarChart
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

            // 2. Period Navigation Header (< Week Range / Month / FY >)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = activeHeaderTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val prevInteraction = remember { MutableInteractionSource() }
                    FilledTonalIconButton(
                        onClick = {
                            haptics.click()
                            if (mode == SpendingChartMode.CATEGORIES) categoryOffset-- else expenseOffset--
                        },
                        interactionSource = prevInteraction,
                        modifier = Modifier
                            .size(32.dp)
                            .pressScale(prevInteraction, targetScale = 0.92f),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "Previous",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    val nextInteraction = remember { MutableInteractionSource() }
                    FilledTonalIconButton(
                        onClick = {
                            if (activeOffset < 0) {
                                haptics.click()
                                if (mode == SpendingChartMode.CATEGORIES) categoryOffset++ else expenseOffset++
                            }
                        },
                        enabled = activeOffset < 0,
                        interactionSource = nextInteraction,
                        modifier = Modifier
                            .size(32.dp)
                            .pressScale(nextInteraction, targetScale = 0.92f),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.45f),
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Next",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // 3. Active Mode Content (Expenses Bar Chart vs Category Breakdown Donut Chart)
            AnimatedContent(
                targetState = mode,
                transitionSpec = {
                    val enter = fadeIn(
                        animationSpec = tween(SpendTrackMotion.DurationNormal, easing = SpendTrackMotion.EaseOut),
                    ) + scaleIn(
                        initialScale = 0.96f,
                        animationSpec = tween(SpendTrackMotion.DurationNormal, easing = SpendTrackMotion.EaseOut),
                    )
                    val exit = fadeOut(
                        animationSpec = tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
                    ) + scaleOut(
                        targetScale = 0.98f,
                        animationSpec = tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
                    )
                    enter togetherWith exit
                },
                label = "SpendingChartModeTransition",
            ) { currentMode ->
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (currentMode) {
                        SpendingChartMode.EXPENSES -> {
                            ExpensesChartSection(
                                analytics = analytics,
                                selectedBucket = selectedBucket,
                                selectedBucketIndex = selectedBucketIndex,
                                selectedCategoryId = selectedCategoryId,
                                activeSplits = expenseModeSplits,
                                period = expensePeriod,
                                offset = expenseOffset,
                                palette = palette,
                                onSelectBucket = { idx ->
                                    haptics.selection()
                                    selectedBucketIndex = if (selectedBucketIndex == idx) null else idx
                                },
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
                                isBucketScoped = false,
                                onClearBucketScope = {},
                                selectedCategoryId = selectedCategoryId,
                                onToggleCategory = { catId ->
                                    haptics.selection()
                                    selectedCategoryId = if (selectedCategoryId == catId) null else catId
                                },
                                onClearCategory = {
                                    if (selectedCategoryId != null) {
                                        haptics.selection()
                                        selectedCategoryId = null
                                    }
                                },
                                palette = palette,
                                onApplyCategoryFilter = onApplyCategoryFilter,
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
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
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
                    splits = categoryModeSplits,
                    selectedCategoryId = selectedCategoryId,
                    onToggleCategory = { catId ->
                        haptics.selection()
                        selectedCategoryId = if (selectedCategoryId == catId) null else catId
                    },
                    palette = palette,
                )
            }
        }
    }
}

@Composable
private fun ExpensesChartSection(
    analytics: SpendingAnalyticsData,
    selectedBucket: SpendingChartBucket?,
    selectedBucketIndex: Int?,
    selectedCategoryId: Long?,
    activeSplits: List<CategorySplitItem>,
    period: SpendingChartPeriod,
    offset: Int,
    palette: List<Color>,
    onSelectBucket: (Int) -> Unit,
) {
    val buckets = analytics.buckets
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer
    val surfaceContainerHighest = MaterialTheme.colorScheme.surfaceContainerHighest

    val selectedCategorySplit = selectedCategoryId?.let { id -> activeSplits.find { it.categoryId == id } }

    val displayAmount = when {
        selectedCategorySplit != null -> selectedCategorySplit.amountPaise
        selectedBucket != null -> selectedBucket.expensePaise
        else -> analytics.totalExpensePaise
    }
    val displaySubtitle = when {
        selectedCategorySplit != null && selectedBucket != null ->
            "${selectedCategorySplit.name} · ${selectedBucket.fullLabel}"
        selectedCategorySplit != null ->
            "${selectedCategorySplit.name} · ${analytics.headerTitle}"
        selectedBucket != null -> selectedBucket.fullLabel
        else -> null
    }

    val benchmarkAvgPaise = if (selectedCategoryId != null && buckets.isNotEmpty()) {
        buckets.sumOf { bucket ->
            bucket.expenseSegments.firstOrNull { it.categoryId == selectedCategoryId }?.amountPaise ?: 0L
        } / buckets.size
    } else {
        analytics.averageExpensePaise
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AnimatedContent(
                targetState = formatIndianMoney(displayAmount),
                transitionSpec = { SpendTrackMotion.numberTransition() },
                label = "ExpensesHeadlineAmount",
            ) { amountText ->
                Text(
                    text = amountText,
                    style = MaterialTheme.typography.titleLarge.merge(TabularStyle),
                    fontWeight = FontWeight.SemiBold,
                    color = onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (displaySubtitle != null) {
                Surface(
                    onClick = { selectedBucketIndex?.let(onSelectBucket) },
                    enabled = selectedBucketIndex != null,
                    shape = RoundedCornerShape(100),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = displaySubtitle,
                            style = MaterialTheme.typography.labelSmall.merge(TabularStyle),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (selectedBucketIndex != null) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Clear selection",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
            }
        }

        if (analytics.totalExpensePaise == 0L) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No expenses recorded for ${analytics.headerTitle}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = onSurfaceVariant,
                )
            }
        } else {
            val shouldAnimate = remember { ChartAnimationState.shouldAnimate("SpendingExpensesChart") }
            val animatable = remember { Animatable(if (shouldAnimate) 0f else 1f) }
            val chartKey = remember(period, offset, analytics.totalExpensePaise) {
                "$period-$offset-${analytics.totalExpensePaise}"
            }
            LaunchedEffect(chartKey) {
                if (shouldAnimate && animatable.value < 1f) {
                    animatable.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = SpendTrackMotion.DurationChart,
                            easing = SpendTrackMotion.EaseOut,
                        ),
                    )
                }
            }
            val chartProgress = animatable.value

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(186.dp)
                    .pointerInput(period, offset, buckets) {
                        detectTapGestures { tapOffset ->
                            val yAxisWidth = 46.dp.toPx()
                            val chartWidth = (size.width - yAxisWidth).coerceAtLeast(1f)
                            if (tapOffset.x <= chartWidth && buckets.isNotEmpty()) {
                                val slotWidth = chartWidth / buckets.size
                                val clicked = (tapOffset.x / slotWidth).toInt().coerceIn(0, buckets.lastIndex)
                                onSelectBucket(clicked)
                            }
                        }
                    },
            ) {
                if (size.width <= 0f || size.height <= 0f || buckets.isEmpty()) return@Canvas

                val yAxisWidth = 46.dp.toPx()
                val chartWidth = (size.width - yAxisWidth).coerceAtLeast(1f)
                val count = buckets.size
                val slotWidth = chartWidth / count

                val baseline = size.height - 24.dp.toPx()
                val chartTop = 18.dp.toPx()
                val chartHeight = baseline - chartTop
                val maxVal = analytics.maxExpenseValue.coerceAtLeast(1L)

                val yAxisPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = onSurfaceVariant.copy(alpha = 0.72f).toArgb()
                    textSize = 10.sp.toPx()
                    textAlign = android.graphics.Paint.Align.RIGHT
                }
                val avgAxisPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = onSurfaceVariant.copy(alpha = 0.55f).toArgb()
                    textSize = 9.5.sp.toPx()
                    textAlign = android.graphics.Paint.Align.RIGHT
                }
                val labelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = onSurfaceVariant.toArgb()
                    textSize = if (period == SpendingChartPeriod.YEAR) 10.sp.toPx() else 11.sp.toPx()
                    textAlign = android.graphics.Paint.Align.CENTER
                }
                val labelActivePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = primary.toArgb()
                    textSize = if (period == SpendingChartPeriod.YEAR) 10.sp.toPx() else 11.sp.toPx()
                    textAlign = android.graphics.Paint.Align.CENTER
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                }

                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
                val targetAvgY = if (benchmarkAvgPaise > 0L) {
                    baseline - (chartHeight * (benchmarkAvgPaise.toFloat() / maxVal.toFloat()))
                } else null
                val minLabelDistance = 12.dp.toPx()

                val yLevels = listOf(
                    chartTop to maxVal,
                    chartTop + chartHeight / 2f to maxVal / 2L,
                    baseline to 0L,
                )
                yLevels.forEach { (y, value) ->
                    drawLine(
                        color = outlineVariant.copy(alpha = 0.35f),
                        start = Offset(0f, y),
                        end = Offset(chartWidth, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dashEffect,
                    )
                    val collidesWithAvg = targetAvgY != null && abs(y - targetAvgY) < minLabelDistance
                    if (!collidesWithAvg) {
                        drawContext.canvas.nativeCanvas.drawText(
                            SpendingChartsCalculator.formatCompactAxisMoney(value),
                            size.width,
                            y + 3.5.dp.toPx(),
                            yAxisPaint,
                        )
                    }
                }

                if (benchmarkAvgPaise > 0L) {
                    val avgY = baseline - (chartHeight * (benchmarkAvgPaise.toFloat() / maxVal.toFloat())) * chartProgress
                    drawLine(
                        color = onSurfaceVariant.copy(alpha = 0.24f),
                        start = Offset(0f, avgY),
                        end = Offset(chartWidth, avgY),
                        strokeWidth = 0.9.dp.toPx(),
                        pathEffect = dashEffect,
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        SpendingChartsCalculator.formatCompactAxisMoney(benchmarkAvgPaise),
                        size.width,
                        avgY + 3.5.dp.toPx(),
                        avgAxisPaint,
                    )
                }

                val seriesValues = buckets.map { it.expensePaise }
                val anchorIndex = buckets.indexOfFirst { it.isAnchor }.takeIf { it >= 0 }
                drawLineAreaSeries(
                    values = seriesValues,
                    maxValue = maxVal,
                    slotWidth = slotWidth,
                    chartTop = chartTop,
                    baseline = baseline,
                    progress = chartProgress,
                    lineColor = primary,
                    surfaceColor = surfaceContainer,
                    selectedIndex = selectedBucketIndex,
                    anchorIndex = anchorIndex,
                )

                buckets.forEachIndexed { index, bucket ->
                    val centerX = index * slotWidth + slotWidth / 2f
                    val isHighlighted = selectedBucketIndex == index || (selectedBucketIndex == null && bucket.isAnchor)
                    val textToDraw = if (period == SpendingChartPeriod.MONTH && slotWidth < 30.dp.toPx()) {
                        bucket.label.take(1)
                    } else {
                        bucket.label
                    }
                    drawContext.canvas.nativeCanvas.drawText(
                        textToDraw,
                        centerX,
                        size.height - 2.dp.toPx(),
                        if (isHighlighted) labelActivePaint else labelPaint,
                    )
                }
            }
        }
    }
}

private data class DonutSliceArc(
    val item: CategorySplitItem,
    val startDeg: Float,
    val sweepDeg: Float,
)

private fun computeDonutSliceArcs(splits: List<CategorySplitItem>): List<DonutSliceArc> {
    if (splits.isEmpty()) return emptyList()
    val n = splits.size
    if (n == 1) {
        return listOf(DonutSliceArc(item = splits[0], startDeg = 0f, sweepDeg = 360f))
    }
    val gapDeg = 2.0f
    val totalGap = gapDeg * n
    val availableDeg = (360f - totalGap).coerceAtLeast(180f)
    val totalPaise = splits.sumOf { it.amountPaise }.coerceAtLeast(1L)

    // Guarantee every visible category slice has a minimum clickable sweep without overflowing 360°
    val minSweep = (availableDeg / n).coerceAtMost(3.5f)
    val rawSweeps = splits.map { ((it.amountPaise.toDouble() / totalPaise.toDouble()) * availableDeg).toFloat() }
    val clamped = rawSweeps.map { it.coerceAtLeast(minSweep) }
    val clampedSum = clamped.sum().coerceAtLeast(1f)
    val scale = availableDeg / clampedSum

    var cursor = 0f
    return splits.mapIndexed { idx, item ->
        val sweep = clamped[idx] * scale
        val arc = DonutSliceArc(item = item, startDeg = cursor, sweepDeg = sweep)
        cursor += sweep + gapDeg
        arc
    }
}

@Composable
private fun CategoryBreakdownDonutSection(
    splitSide: CategorySplitSide,
    splits: List<CategorySplitItem>,
    totalAmountPaise: Long,
    scopeLabel: String,
    isBucketScoped: Boolean,
    onClearBucketScope: () -> Unit,
    selectedCategoryId: Long?,
    onToggleCategory: (Long) -> Unit,
    onClearCategory: () -> Unit,
    palette: List<Color>,
    onApplyCategoryFilter: ((Long) -> Unit)?,
) {
    val selectedItem = selectedCategoryId?.let { id -> splits.find { it.categoryId == id } }
    val selectedColor = selectedItem?.let { resolveCategoryColor(it.colorIndex, it.colorHex, palette) }
    val arcs = remember(splits) { computeDonutSliceArcs(splits) }
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Heading & Quick Action Chips ("Category Breakdown" + Filter / All Period)
        CategoryHeaderRow(
            title = "Category Breakdown",
            subtitle = "${splitSide.label} · $scopeLabel",
            selectedCategoryId = selectedCategoryId,
            isBucketScoped = isBucketScoped,
            onClearBucketScope = onClearBucketScope,
            onApplyCategoryFilter = onApplyCategoryFilter,
        )

        if (splits.isEmpty() || totalAmountPaise <= 0L) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PieChart,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        text = "No ${splitSide.label.lowercase()} recorded for $scopeLabel",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            val shouldAnimate = remember { ChartAnimationState.shouldAnimate("SpendingDonutChart") }
            val animatable = remember { Animatable(if (shouldAnimate) 0f else 1f) }
            val donutKey = remember(splitSide, scopeLabel, totalAmountPaise, splits.size) {
                "$splitSide-$scopeLabel-$totalAmountPaise-${splits.size}"
            }
            LaunchedEffect(donutKey) {
                if (shouldAnimate && animatable.value < 1f) {
                    animatable.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = SpendTrackMotion.DurationChart + 40,
                            easing = SpendTrackMotion.EaseOut,
                        ),
                    )
                }
            }
            val sweepProgress = animatable.value

            // Pre-animate slice emphasis uniformly
            val popFraction by animateFloatAsState(
                targetValue = if (selectedCategoryId != null) 1f else 0f,
                animationSpec = tween(durationMillis = 170, easing = SpendTrackMotion.EaseOut),
                label = "DonutSliceEmphasis",
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier.size(220.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(
                        modifier = Modifier
                            .size(220.dp)
                            .pointerInput(arcs) {
                                detectTapGestures { tapOffset ->
                                    if (arcs.isEmpty()) return@detectTapGestures
                                    val cx = size.width / 2f
                                    val cy = size.height / 2f
                                    val dx = tapOffset.x - cx
                                    val dy = tapOffset.y - cy
                                    val dist = hypot(dx, dy)
                                    val baseOuter = (minOf(size.width, size.height) / 2f) - 10.dp.toPx()
                                    val strokeWidth = 28.dp.toPx()
                                    val innerBound = (baseOuter - strokeWidth - 14.dp.toPx()).coerceAtLeast(0f)
                                    val outerBound = baseOuter + 14.dp.toPx()

                                    if (dist < innerBound) {
                                        onClearCategory()
                                        return@detectTapGestures
                                    }
                                    if (dist <= outerBound) {
                                        var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f
                                        if (deg < 0f) deg += 360f
                                        val matched = arcs.firstOrNull { arc ->
                                            val start = (arc.startDeg - 1.2f).coerceAtLeast(0f)
                                            val end = (arc.startDeg + arc.sweepDeg + 1.2f).coerceAtMost(360f)
                                            deg in start..end
                                        } ?: arcs.lastOrNull()
                                        matched?.let { onToggleCategory(it.item.categoryId) }
                                    }
                                }
                            },
                    ) {
                        val strokePx = 28.dp.toPx()
                        val expandPx = 6.dp.toPx()
                        val ringRadius = (minOf(size.width, size.height) / 2f) - strokePx / 2f - 10.dp.toPx()
                        if (ringRadius <= 0f) return@Canvas

                        val center = Offset(size.width / 2f, size.height / 2f)
                        drawCircle(
                            color = trackColor,
                            radius = ringRadius,
                            center = center,
                            style = Stroke(width = strokePx),
                        )

                        arcs.forEach { arc ->
                            val isSelected = selectedCategoryId == arc.item.categoryId
                            val isDimmed = selectedCategoryId != null && !isSelected
                            val baseColor = resolveCategoryColor(arc.item.colorIndex, arc.item.colorHex, palette)
                            val alpha = if (isDimmed) 0.25f else 1.0f
                            val effectiveStroke = if (isSelected) strokePx + expandPx * popFraction else strokePx
                            val effectiveRadius = if (isSelected) ringRadius + (expandPx * 0.45f) * popFraction else ringRadius
                            val topLeft = Offset(center.x - effectiveRadius, center.y - effectiveRadius)
                            val arcSize = Size(effectiveRadius * 2f, effectiveRadius * 2f)

                            val visibleSweep = (arc.sweepDeg * sweepProgress).coerceAtLeast(0.1f)
                            drawArc(
                                color = baseColor.copy(alpha = alpha),
                                startAngle = -90f + arc.startDeg,
                                sweepAngle = visibleSweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(width = effectiveStroke, cap = StrokeCap.Butt),
                            )
                        }
                    }

                    // Interactive Center Readout inside the donut hole
                    val centerAmount = selectedItem?.amountPaise ?: totalAmountPaise
                    val centerAmountStr = formatIndianMoney(centerAmount)
                    Column(
                        modifier = Modifier
                            .widthIn(max = 122.dp)
                            .padding(horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (selectedColor != null) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(selectedColor),
                                )
                            }
                            Text(
                                text = selectedItem?.name ?: "Total ${splitSide.label}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        AnimatedContent(
                            targetState = centerAmountStr,
                            transitionSpec = { SpendTrackMotion.numberTransition() },
                            label = "DonutCenterAmount",
                        ) { formatted ->
                            Text(
                                text = formatted,
                                style = (
                                    if (formatted.length > 10) {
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
                        }
                        if (selectedItem != null) {
                            Text(
                                text = selectedItem.percentageFormatted,
                                style = MaterialTheme.typography.labelSmall.merge(TabularStyle),
                                fontWeight = FontWeight.SemiBold,
                                color = selectedColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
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
                enter = fadeIn(tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut)) +
                    scaleIn(initialScale = 0.94f, animationSpec = tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut)),
                exit = fadeOut(tween(SpendTrackMotion.DurationPress, easing = SpendTrackMotion.EaseOut)) +
                    scaleOut(targetScale = 0.96f, animationSpec = tween(SpendTrackMotion.DurationPress, easing = SpendTrackMotion.EaseOut)),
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
                enter = fadeIn(tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut)) +
                    scaleIn(initialScale = 0.94f, animationSpec = tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut)),
                exit = fadeOut(tween(SpendTrackMotion.DurationPress, easing = SpendTrackMotion.EaseOut)) +
                    scaleOut(targetScale = 0.96f, animationSpec = tween(SpendTrackMotion.DurationPress, easing = SpendTrackMotion.EaseOut)),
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
    splits: List<CategorySplitItem>,
    selectedCategoryId: Long?,
    onToggleCategory: (Long) -> Unit,
    palette: List<Color>,
) {
    val haptics = rememberSpendTrackHaptics()
    var showAll by rememberSaveable(splitSide) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (splits.isNotEmpty()) {
            val displayedSplits = if (showAll || splits.size <= 5) splits else splits.take(5)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                displayedSplits.forEach { item ->
                    val color = resolveCategoryColor(item.colorIndex, item.colorHex, palette)
                    val isSelected = selectedCategoryId == item.categoryId
                    val isDimmed = selectedCategoryId != null && !isSelected

                    CategorySplitRow(
                        item = item,
                        color = color,
                        isSelected = isSelected,
                        isDimmed = isDimmed,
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
    isSelected: Boolean,
    isDimmed: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val rowBg by animateColorAsState(
        targetValue = if (isSelected) color.copy(alpha = 0.13f) else Color.Transparent,
        animationSpec = tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
        label = "CategoryRowBg_${item.categoryId}",
    )
    val rowAlpha by animateFloatAsState(
        targetValue = if (isDimmed) 0.48f else 1.0f,
        animationSpec = tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
        label = "CategoryRowAlpha_${item.categoryId}",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) color.copy(alpha = 0.45f) else Color.Transparent,
        animationSpec = tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
        label = "CategoryRowBorder_${item.categoryId}",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = rowAlpha }
            .pressScale(interactionSource, targetScale = 0.98f)
            .clip(RoundedCornerShape(14.dp))
            .background(rowBg)
            .border(width = 1.dp, color = borderColor, shape = RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (item.transactionCount == 1) "1 transaction" else "${item.transactionCount} transactions",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (isSelected) color.copy(alpha = 0.20f) else MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Text(
                text = item.percentageFormatted,
                style = MaterialTheme.typography.labelSmall.merge(TabularStyle),
                fontWeight = FontWeight.SemiBold,
                color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                maxLines = 1,
                softWrap = false,
            )
        }
        Text(
            text = formatIndianMoney(item.amountPaise),
            style = MaterialTheme.typography.labelLarge.merge(TabularStyle),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}
