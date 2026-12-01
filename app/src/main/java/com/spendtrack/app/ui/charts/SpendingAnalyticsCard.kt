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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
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
import com.spendtrack.app.ui.formatIndianMoney
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import java.time.LocalDate
import kotlin.math.abs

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
    val hapticFeedback = LocalHapticFeedback.current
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
            .animateContentSize(
                animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
            ),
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
                            .pressScale(prevInteraction, targetScale = SpendTrackMotion.ScaleIcon),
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
                            .pressScale(nextInteraction, targetScale = SpendTrackMotion.ScaleIcon),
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
                                reducedMotion = reducedMotion,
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
    reducedMotion: Boolean = rememberReducedMotionEnabled(),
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
                transitionSpec = { SpendTrackMotion.numberTransition(reducedMotion) },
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
            val shouldAnimate = remember(reducedMotion) {
                !reducedMotion && ChartAnimationState.shouldAnimate("SpendingExpensesChart")
            }
            val animatable = remember(reducedMotion) { Animatable(if (shouldAnimate) 0f else 1f) }
            val chartKey = remember(period, offset, analytics.totalExpensePaise) {
                "$period-$offset-${analytics.totalExpensePaise}"
            }
            LaunchedEffect(chartKey, reducedMotion) {
                if (!reducedMotion && shouldAnimate && animatable.value < 1f) {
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
