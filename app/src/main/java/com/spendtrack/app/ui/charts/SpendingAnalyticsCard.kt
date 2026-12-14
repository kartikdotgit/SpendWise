package com.spendtrack.app.ui.charts

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalToggleButton
import androidx.compose.material3.FilledTonalToggleButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ripple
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.domain.formatIndianMoney
import com.spendtrack.app.ui.animation.ChartAnimationState
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.theme.SpendTrackThemeTokens
import java.time.LocalDate
import kotlin.math.sqrt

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
    var splitSideName by rememberSaveable { mutableStateOf(CategorySplitSide.EXPENSES.name) }
    var selectedCategoryId by remember(
        modeName,
        splitSideName,
        expensePeriodName,
        expenseOffset,
        categoryPeriodName,
        categoryOffset,
    ) {
        mutableStateOf<Long?>(null)
    }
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
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                                onSplitSideChange = { newSide ->
                                    if (splitSide != newSide) {
                                        haptics.selection()
                                        splitSideName = newSide.name
                                        selectedCategoryId = null
                                    }
                                },
                                splits = categoryModeSplits,
                                totalAmountPaise = if (splitSide == CategorySplitSide.INCOME) {
                                    categoryAnalytics.incomeTotalPaise
                                } else {
                                    categoryAnalytics.expenseTotalPaise
                                },
                                scopeLabel = categoryAnalytics.headerTitle,
                                compactScopeLabel = categoryAnalytics.compactPillLabel,
                                selectedCategoryId = selectedCategoryId,
                                onToggleCategory = { catId ->
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedCategoryId = if (selectedCategoryId == catId) null else catId
                                },
                                onSelectCategory = { catId ->
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedCategoryId = catId
                                },
                                onClearCategory = {
                                    if (selectedCategoryId != null) {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedCategoryId = null
                                    }
                                },
                                palette = palette,
                                isDark = isDark,
                                isTrueBlackOled = isTrueBlackOled,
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

private fun updateSquircleSectorPath(path: Path, geom: SquircleSectorGeometry) {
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
    path.apply {
        rewind()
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

private data class ChordSafeDonutCenterMetrics(
    val safeRadiusDp: Dp,
    val topMaxWidthDp: Dp,
    val amountMaxWidthDp: Dp,
    val bottomMaxWidthDp: Dp,
    val topFontSize: TextUnit,
    val amountFontSize: TextUnit,
    val bottomFontSize: TextUnit,
    val verticalSpacingDp: Dp,
)

private fun chordWidthAtOffsetPx(radiusPx: Float, yOffsetPx: Float): Float {
    val clampedY = yOffsetPx.coerceIn(0f, (radiusPx * 0.98f).coerceAtLeast(0f))
    val inside = (radiusPx * radiusPx) - (clampedY * clampedY)
    return if (inside <= 0f) 0f else 2f * sqrt(inside)
}

@Composable
private fun rememberChordSafeDonutCenterMetrics(
    safeCircleRadiusPx: Float,
    topLabelText: String,
    isDefaultTopLabel: Boolean,
    amountText: String,
    bottomPillText: String,
): ChordSafeDonutCenterMetrics {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val fontScale = density.fontScale

    return remember(
        safeCircleRadiusPx,
        topLabelText,
        isDefaultTopLabel,
        amountText,
        bottomPillText,
        density,
        fontScale,
    ) {
        val labelBaseStyle = TextStyle(
            fontWeight = if (isDefaultTopLabel) FontWeight.Medium else FontWeight.SemiBold,
            letterSpacing = 0.2.sp,
        )
        val amountBaseStyle = TabularStyle.copy(
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.25).sp,
        )
        val pillBaseStyle = TabularStyle.copy(
            fontWeight = if (isDefaultTopLabel) FontWeight.Medium else FontWeight.SemiBold,
            letterSpacing = 0.1.sp,
        )

        val maxGroupHeightPx = (safeCircleRadiusPx * 1.48f).coerceAtLeast(48f)
        val spacingDp = if (fontScale > 1.2f) 3.dp else 4.dp
        val spacingPx = with(density) { spacingDp.toPx() }
        val pillChromePadHPx = with(density) { 18.dp.toPx() }
        val pillChromePadVPx = with(density) { 6.dp.toPx() }
        val dotReservePx = if (isDefaultTopLabel) 0f else with(density) { 13.dp.toPx() }

        fun fitsSpFloor(dpFloor: Float): TextUnit = with(density) { dpFloor.dp.toSp() }

        val minAmountSize = minOf(11f, fitsSpFloor(10.5f).value).sp
        val amountCandidates = listOf(20f, 18.5f, 17f, 15.5f, 14.5f, 13.5f, 12.5f, 11.5f, 11f)
            .map { it.sp }
            .filter { it.value >= minAmountSize.value } + listOf(minAmountSize)

        var chosenAmountSize = amountCandidates.last()
        var chosenAmountHeightPx = with(density) { 16.dp.toPx() }
        var amountMaxWidthPx = safeCircleRadiusPx * 1.6f

        for (candidate in amountCandidates.distinct()) {
            val result = textMeasurer.measure(
                text = amountText,
                style = amountBaseStyle.copy(fontSize = candidate),
                maxLines = 1,
                softWrap = false,
            )
            val estHalfH = result.size.height / 2f
            val availableAtBand = chordWidthAtOffsetPx(safeCircleRadiusPx, maxOf(estHalfH, safeCircleRadiusPx * 0.18f)) * 0.93f
            if (result.size.width <= availableAtBand) {
                chosenAmountSize = candidate
                chosenAmountHeightPx = result.size.height.toFloat()
                amountMaxWidthPx = availableAtBand
                break
            }
            if (candidate == amountCandidates.last()) {
                chosenAmountSize = candidate
                chosenAmountHeightPx = result.size.height.toFloat()
                amountMaxWidthPx = availableAtBand
            }
        }

        // If extreme font scale caused even min sp floor to overflow chord, fit to physical dp bounds.
        if (textMeasurer.measure(
                text = amountText,
                style = amountBaseStyle.copy(fontSize = chosenAmountSize),
                maxLines = 1,
                softWrap = false,
            ).size.width > amountMaxWidthPx
        ) {
            var fittedDp = 11f
            while (fittedDp >= 7.5f) {
                val candidate = fitsSpFloor(fittedDp)
                val measured = textMeasurer.measure(
                    text = amountText,
                    style = amountBaseStyle.copy(fontSize = candidate),
                    maxLines = 1,
                    softWrap = false,
                )
                chosenAmountSize = candidate
                chosenAmountHeightPx = measured.size.height.toFloat()
                if (measured.size.width <= amountMaxWidthPx) break
                fittedDp -= 0.5f
            }
        }

        val remainingHeightEachPx = ((maxGroupHeightPx - chosenAmountHeightPx - spacingPx * 2f) / 2f).coerceAtLeast(14f)
        val topCenterBandOffsetPx = (chosenAmountHeightPx / 2f) + spacingPx + (remainingHeightEachPx * 0.85f)
        val outerChordPx = chordWidthAtOffsetPx(safeCircleRadiusPx, topCenterBandOffsetPx) * 0.90f

        val topMinSp = minOf(9.5f, fitsSpFloor(9.5f).value).sp
        val topCandidates = listOf(11.5f, 11f, 10.5f, 10f).map { it.sp }.filter { it.value >= topMinSp.value } + listOf(topMinSp)
        var chosenTopSize = topCandidates.last()
        if (isDefaultTopLabel) {
            for (candidate in topCandidates.distinct()) {
                val measured = textMeasurer.measure(
                    text = topLabelText,
                    style = labelBaseStyle.copy(fontSize = candidate),
                    maxLines = 1,
                    softWrap = false,
                )
                if (measured.size.width + dotReservePx <= outerChordPx && measured.size.height <= remainingHeightEachPx) {
                    chosenTopSize = candidate
                    break
                }
            }
        } else {
            // Selected category name may ellipsize if too long, keep legible size fitting vertical headroom.
            for (candidate in topCandidates.distinct()) {
                val measured = textMeasurer.measure(
                    text = topLabelText,
                    style = labelBaseStyle.copy(fontSize = candidate),
                    maxLines = 1,
                    softWrap = false,
                )
                if (measured.size.height <= remainingHeightEachPx) {
                    chosenTopSize = candidate
                    break
                }
            }
        }

        val pillCandidates = listOf(11f, 10.5f, 10f, 9.5f).map { it.sp }.filter { it.value >= topMinSp.value } + listOf(topMinSp)
        var chosenBottomSize = pillCandidates.last()
        for (candidate in pillCandidates.distinct()) {
            val measured = textMeasurer.measure(
                text = bottomPillText,
                style = pillBaseStyle.copy(fontSize = candidate),
                maxLines = 1,
                softWrap = false,
            )
            if (measured.size.width + pillChromePadHPx <= outerChordPx &&
                measured.size.height + pillChromePadVPx <= remainingHeightEachPx + 4f
            ) {
                chosenBottomSize = candidate
                break
            }
        }

        with(density) {
            ChordSafeDonutCenterMetrics(
                safeRadiusDp = safeCircleRadiusPx.toDp(),
                topMaxWidthDp = outerChordPx.coerceAtLeast(48f).toDp(),
                amountMaxWidthDp = amountMaxWidthPx.coerceAtLeast(56f).toDp(),
                bottomMaxWidthDp = outerChordPx.coerceAtLeast(48f).toDp(),
                topFontSize = chosenTopSize,
                amountFontSize = chosenAmountSize,
                bottomFontSize = chosenBottomSize,
                verticalSpacingDp = spacingDp,
            )
        }
    }
}

@Composable
private fun CompactFlowChips(
    splitSide: CategorySplitSide,
    onSplitSideChange: (CategorySplitSide) -> Unit,
    isDark: Boolean,
    isTrueBlackOled: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val semanticPositive = SpendTrackThemeTokens.semanticColors.positive
    val trackColor = lerp(
        colors.surfaceContainer,
        colors.surfaceContainerHigh,
        if (isDark) 0.88f else 0.72f,
    )
    val trackBorderColor = colors.outlineVariant.copy(alpha = if (isTrueBlackOled) 0.28f else 0.16f)

    val options = listOf(
        CategorySplitSide.EXPENSES to "Expense",
        CategorySplitSide.INCOME to "Income",
    )

    Layout(
        modifier = Modifier
            .semantics { role = Role.Tab },
        content = {
            // Child 0: Compact 33dp visible track background
            Box(
                modifier = Modifier
                    .testTag("FlowChipTrack")
                    .clip(CircleShape)
                    .background(trackColor)
                    .border(0.75.dp, trackBorderColor, CircleShape),
            )

            // Children 1..2: 48dp accessible non-overlapping touch targets around compact 27dp visual pills
            options.forEach { (side, chipLabel) ->
                val isSelected = splitSide == side
                val chipBg by animateColorAsState(
                    targetValue = when {
                        !isSelected -> Color.Transparent
                        side == CategorySplitSide.EXPENSES -> if (isDark) {
                            lerp(colors.surfaceContainerHigh, colors.errorContainer, 0.48f)
                        } else {
                            lerp(colors.surfaceContainerHigh, colors.errorContainer, 0.65f)
                        }
                        else -> if (isDark) {
                            lerp(colors.surfaceContainerHigh, semanticPositive, 0.22f)
                        } else {
                            lerp(colors.surfaceContainerHigh, semanticPositive, 0.14f)
                        }
                    },
                    animationSpec = tween(durationMillis = SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
                    label = "CompactFlowChipBg_${side.name}",
                )
                val chipFg by animateColorAsState(
                    targetValue = when {
                        !isSelected -> colors.onSurfaceVariant
                        side == CategorySplitSide.EXPENSES -> if (isDark) {
                            colors.onErrorContainer
                        } else {
                            lerp(colors.error, colors.onErrorContainer, 0.58f)
                        }
                        else -> if (isDark) {
                            lerp(colors.onSurface, semanticPositive, 0.78f)
                        } else {
                            semanticPositive
                        }
                    },
                    animationSpec = tween(durationMillis = SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
                    label = "CompactFlowChipFg_${side.name}",
                )
                val interactionSource = remember { MutableInteractionSource() }

                Box(
                    modifier = Modifier
                        .testTag("FlowChip_${side.name}")
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .height(48.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                            contentDescription = chipLabel
                        }
                        .clickable(
                            interactionSource = interactionSource,
                            indication = ripple(bounded = true),
                            onClick = { onSplitSideChange(side) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .testTag("FlowChipVisual_${side.name}")
                            .height(27.dp)
                            .clip(CircleShape)
                            .background(chipBg)
                            .padding(horizontal = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = chipLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = chipFg,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val slot0 = measurables[1].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val slot1 = measurables[2].measure(constraints.copy(minWidth = 0, minHeight = 0))

        val endPadPx = 3.dp.roundToPx()
        val gapPx = 2.dp.roundToPx()
        val trackHeightPx = 33.dp.roundToPx()
        val trackWidthPx = endPadPx * 2 + slot0.width + gapPx + slot1.width
        val trackPlaceable = measurables[0].measure(Constraints.fixed(trackWidthPx, trackHeightPx))

        val layoutHeight = maxOf(trackHeightPx, slot0.height, slot1.height)
        layout(trackWidthPx, layoutHeight) {
            trackPlaceable.placeRelative(0, (layoutHeight - trackHeightPx) / 2)
            slot0.placeRelative(endPadPx, (layoutHeight - slot0.height) / 2)
            slot1.placeRelative(endPadPx + slot0.width + gapPx, (layoutHeight - slot1.height) / 2)
        }
    }
}

@Composable
private fun ResponsiveCategoryBreakdownHeader(
    title: String,
    subtitle: String,
    splitSide: CategorySplitSide,
    onSplitSideChange: (CategorySplitSide) -> Unit,
    isDark: Boolean,
    isTrueBlackOled: Boolean,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val colors = MaterialTheme.colorScheme
    val titleStyle = MaterialTheme.typography.titleSmall.copy(
        fontWeight = FontWeight.SemiBold,
        color = colors.onSurface,
    )
    val subtitleStyle = MaterialTheme.typography.labelSmall.copy(
        color = colors.onSurfaceVariant,
    )

    val singleLineTitleWidthPx = remember(title, titleStyle, textMeasurer, density, density.fontScale) {
        textMeasurer.measure(
            text = title,
            style = titleStyle,
            maxLines = 1,
            softWrap = false,
        ).size.width
    }

    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Column(
                modifier = Modifier.testTag("BreakdownHeaderMeta"),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = titleStyle,
                )
                Text(
                    text = subtitle,
                    style = subtitleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            CompactFlowChips(
                splitSide = splitSide,
                onSplitSideChange = onSplitSideChange,
                isDark = isDark,
                isTrueBlackOled = isTrueBlackOled,
            )
        },
    ) { measurables, constraints ->
        val togglePlaceable = measurables[1].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val minGapPx = 10.dp.roundToPx()
        val stackedGapPx = 2.dp.roundToPx()
        val availableMetaWidth = constraints.maxWidth - minGapPx - togglePlaceable.width
        val fitsHorizontally = singleLineTitleWidthPx <= availableMetaWidth && availableMetaWidth > 0

        if (fitsHorizontally) {
            val metaPlaceable = measurables[0].measure(
                constraints.copy(
                    minWidth = availableMetaWidth,
                    maxWidth = availableMetaWidth,
                    minHeight = 0,
                ),
            )
            val layoutHeight = maxOf(metaPlaceable.height, togglePlaceable.height)
            layout(constraints.maxWidth, layoutHeight) {
                metaPlaceable.placeRelative(0, (layoutHeight - metaPlaceable.height) / 2)
                togglePlaceable.placeRelative(
                    constraints.maxWidth - togglePlaceable.width,
                    (layoutHeight - togglePlaceable.height) / 2,
                )
            }
        } else {
            val metaPlaceable = measurables[0].measure(
                constraints.copy(
                    minWidth = 0,
                    maxWidth = constraints.maxWidth,
                    minHeight = 0,
                ),
            )
            val layoutHeight = metaPlaceable.height + stackedGapPx + togglePlaceable.height
            layout(constraints.maxWidth, layoutHeight) {
                metaPlaceable.placeRelative(0, 0)
                togglePlaceable.placeRelative(0, metaPlaceable.height + stackedGapPx)
            }
        }
    }
}

@Composable
private fun CategoryBreakdownDonutSection(
    splitSide: CategorySplitSide,
    onSplitSideChange: (CategorySplitSide) -> Unit,
    splits: List<CategorySplitItem>,
    totalAmountPaise: Long,
    scopeLabel: String,
    compactScopeLabel: String = scopeLabel,
    selectedCategoryId: Long?,
    onToggleCategory: (Long) -> Unit,
    onSelectCategory: (Long) -> Unit,
    onClearCategory: () -> Unit,
    palette: List<Color>,
    isDark: Boolean,
    isTrueBlackOled: Boolean,
    reducedMotion: Boolean = rememberReducedMotionEnabled(),
) {
    val density = LocalDensity.current
    val haptics = rememberSpendTrackHaptics()

    val selectedItem = selectedCategoryId?.let { id -> splits.find { it.categoryId == id } }
    val selectedColor = selectedItem?.let { resolveCategoryColor(it.colorIndex, it.colorHex, palette) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ResponsiveCategoryBreakdownHeader(
            title = "Category Breakdown",
            subtitle = scopeLabel,
            splitSide = splitSide,
            onSplitSideChange = onSplitSideChange,
            isDark = isDark,
            isTrueBlackOled = isTrueBlackOled,
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            val fontScale = density.fontScale
            val preferredCanvasDp = if (fontScale > 1.15f && maxWidth >= 252.dp) 244.dp else 222.dp
            val canvasSizeDp = minOf(maxWidth, preferredCanvasDp).coerceAtLeast(180.dp)
            val ringThicknessDp = 21.dp
            val radialGapDp = 2.5.dp
            val cornerRadiusDp = 5.dp
            val activeScale = 1.035f
            val safetyMarginDp = 10.dp

            val canvasSizePx = with(density) { canvasSizeDp.toPx() }
            val thicknessPx = with(density) { ringThicknessDp.toPx() }
            val gapPx = with(density) { radialGapDp.toPx() }
            val safetyMarginPx = with(density) { safetyMarginDp.toPx() }
            val baseOuterRadiusPx = (canvasSizePx / 2f) - safetyMarginPx
            val baseInnerRadiusPx = (baseOuterRadiusPx - thicknessPx).coerceAtLeast(1f)
            val safeCircleRadiusPx = (baseInnerRadiusPx - with(density) { 7.dp.toPx() }).coerceAtLeast(24f)

            val isEmptyState = splits.isEmpty() || totalAmountPaise <= 0L
            val arcs = remember(splits, totalAmountPaise, baseInnerRadiusPx, gapPx) {
                if (isEmptyState) emptyList()
                else computeSquircleDonutArcs(
                    splits = splits,
                    innerRadiusPx = baseInnerRadiusPx,
                    gapPx = gapPx,
                )
            }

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
            val donutKey = remember(splitSide, scopeLabel, totalAmountPaise, splits) {
                val sliceSignature = splits.joinToString(",") { "${it.categoryId}:${it.amountPaise}" }
                "$splitSide-$scopeLabel-$totalAmountPaise-$sliceSignature"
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

            val orderedArcs = remember(arcs, selectedCategoryId) {
                arcs.sortedBy { if (it.item.categoryId == selectedCategoryId) 1 else 0 }
            }
            val sectorPaths = remember(arcs) { arcs.associate { it.item.categoryId to Path() } }
            val sliceVisuals = orderedArcs.map { arc ->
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
                        targetValue = if (isDimmed) 0.32f else 1f,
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

            var showCategoryPickerMenu by remember { mutableStateOf(false) }

            val currentArcs by rememberUpdatedState(arcs)
            val currentSplits by rememberUpdatedState(splits)
            val currentSelectedId by rememberUpdatedState(selectedCategoryId)
            val currentOnToggleCategory by rememberUpdatedState(onToggleCategory)
            val currentOnSelectCategory by rememberUpdatedState(onSelectCategory)
            val currentOnClearCategory by rememberUpdatedState(onClearCategory)

            fun stepSelection(delta: Int) {
                val activeSplits = currentSplits
                if (activeSplits.isEmpty()) return
                val curIdx = currentSelectedId?.let { id -> activeSplits.indexOfFirst { it.categoryId == id } } ?: -1
                val nextIdx = if (curIdx < 0) {
                    if (delta >= 0) 0 else activeSplits.lastIndex
                } else {
                    (curIdx + delta + activeSplits.size) % activeSplits.size
                }
                currentOnSelectCategory(activeSplits[nextIdx].categoryId)
            }

            val defaultTopLabel = if (splitSide == CategorySplitSide.INCOME) "Total Income" else "Total Expense"
            val donutA11ySummary = remember(defaultTopLabel, totalAmountPaise, scopeLabel, splits) {
                val formattedTotal = formatIndianMoney(if (splits.isEmpty()) 0L else totalAmountPaise)
                if (splits.isEmpty()) {
                    "Category Breakdown for $scopeLabel, $defaultTopLabel $formattedTotal, no categories recorded"
                } else {
                    val itemsSummary = splits.joinToString("; ") {
                        "${it.name} ${formatIndianMoney(it.amountPaise)} (${it.percentageFormatted})"
                    }
                    "Category Breakdown for $scopeLabel, $defaultTopLabel $formattedTotal, ${splits.size} categories: $itemsSummary"
                }
            }
            val donutA11yState = if (selectedItem != null) {
                "Selected ${selectedItem.name}, ${formatIndianMoney(selectedItem.amountPaise)}, ${selectedItem.percentageFormatted}"
            } else {
                "No category selected"
            }

            Box(
                modifier = Modifier.size(canvasSizeDp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(canvasSizeDp)
                        .testTag("CategoryDonutChart")
                        .focusable()
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown && currentSplits.isNotEmpty()) {
                                when (keyEvent.key) {
                                    Key.DirectionRight, Key.DirectionDown -> {
                                        stepSelection(1)
                                        true
                                    }
                                    Key.DirectionLeft, Key.DirectionUp -> {
                                        stepSelection(-1)
                                        true
                                    }
                                    Key.Escape -> {
                                        currentOnClearCategory()
                                        true
                                    }
                                    else -> false
                                }
                            } else {
                                false
                            }
                        }
                        .semantics {
                            contentDescription = donutA11ySummary
                            stateDescription = donutA11yState
                            if (currentSplits.isNotEmpty()) {
                                onLongClick(label = "Browse all categories") {
                                    showCategoryPickerMenu = true
                                    true
                                }
                                val actions = buildList {
                                    add(CustomAccessibilityAction("Next category") {
                                        stepSelection(1)
                                        true
                                    })
                                    add(CustomAccessibilityAction("Previous category") {
                                        stepSelection(-1)
                                        true
                                    })
                                    if (currentSelectedId != null) {
                                        add(CustomAccessibilityAction("Clear category selection") {
                                            currentOnClearCategory()
                                            true
                                        })
                                    }
                                    currentSplits.take(12).forEach { split ->
                                        add(
                                            CustomAccessibilityAction("Select ${split.name}, ${split.percentageFormatted}") {
                                                currentOnSelectCategory(split.categoryId)
                                                true
                                            },
                                        )
                                    }
                                }
                                customActions = actions
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { tapOffset ->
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
                                },
                                onLongPress = {
                                    if (currentSplits.isNotEmpty()) {
                                        haptics.click()
                                        showCategoryPickerMenu = true
                                    }
                                },
                            )
                        }
                        .drawWithCache {
                            val thickness = ringThicknessDp.toPx()
                            val rOuter = (minOf(size.width, size.height) / 2f) - safetyMarginDp.toPx()
                            val rInner = rOuter - thickness
                            if (rInner <= 0f) return@drawWithCache onDrawBehind {}

                            val rMid = rInner + thickness / 2f
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val ringStroke = Stroke(width = thickness)
                            val borderStroke = Stroke(width = 1.dp.toPx())
                            val wellRadius = (rInner - 3.dp.toPx()).coerceAtLeast(1f)
                            val wellBrush = Brush.verticalGradient(
                                colors = listOf(wellTopColor, wellBottomColor),
                                startY = center.y - wellRadius,
                                endY = center.y + wellRadius,
                            )
                            val haloOuterRadius = (rOuter * activeScale + 8.dp.toPx())
                                .coerceAtMost(minOf(size.width, size.height) / 2f)
                            val haloAlpha = (0.09f * sweepProgress).coerceIn(0f, 0.09f)
                            val haloBrush = if (sliceVisuals.isNotEmpty() && haloOuterRadius > rInner && haloAlpha > 0f) {
                                Brush.radialGradient(
                                    0f to Color.Transparent,
                                    ((rInner * 0.85f) / haloOuterRadius).coerceIn(0f, 0.88f) to animatedHaloTint.copy(alpha = haloAlpha * 0.45f),
                                    (rMid / haloOuterRadius).coerceIn(0f, 0.94f) to animatedHaloTint.copy(alpha = haloAlpha),
                                    1f to Color.Transparent,
                                    center = center,
                                    radius = haloOuterRadius,
                                )
                            } else null

                            val gap = radialGapDp.toPx()
                            val cornerRadius = cornerRadiusDp.toPx()
                            val sliceCount = sliceVisuals.size
                            val visibleSlices = sliceVisuals.mapNotNull { (arc, sliceScale, alphaAndColor) ->
                                val visibleSweep = if (sweepProgress >= 0.999f) arc.sweepDeg
                                    else (360f * sweepProgress - arc.startDeg).coerceIn(0f, arc.sweepDeg)
                                if (visibleSweep <= 0.1f) return@mapNotNull null
                                val path = if (sliceCount == 1 && visibleSweep >= 359.99f) null else {
                                    val geom = computeSquircleSectorGeometry(
                                        arc = arc,
                                        sliceCount = sliceCount,
                                        centerX = center.x,
                                        centerY = center.y,
                                        innerRadius = rInner,
                                        outerRadius = rOuter,
                                        gapPx = gap,
                                        cornerRadiusPx = cornerRadius,
                                        visibleSlotSweepDeg = visibleSweep,
                                    ) ?: return@mapNotNull null
                                    sectorPaths.getValue(arc.item.categoryId).also { updateSquircleSectorPath(it, geom) }
                                }
                                val (alpha, color) = alphaAndColor
                                Triple(path, sliceScale, color.copy(alpha = alpha))
                            }

                            onDrawBehind {
                                if (haloBrush != null) drawCircle(haloBrush, haloOuterRadius, center)
                                drawCircle(wellBrush, wellRadius, center)
                                drawCircle(wellBorderColor, wellRadius, center, style = borderStroke)
                                drawCircle(ambientTrackColor, rMid, center, style = ringStroke)
                                if (sliceCount == 0) drawCircle(emptyTrackColor, rMid, center, style = ringStroke)
                                for ((path, scale, color) in visibleSlices) {
                                    withTransform({ scale(scaleX = scale, scaleY = scale, pivot = center) }) {
                                        if (path == null) drawCircle(color, rMid, center, style = ringStroke)
                                        else drawPath(path, color)
                                    }
                                }
                            }
                        },
                )

                // Bidirectional Interactive Center Readout inside the chord-safe inscribed hole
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
                    modifier = Modifier
                        .testTag("DonutCenterReadout")
                        .semantics {
                            liveRegion = LiveRegionMode.Polite
                        },
                ) { state ->
                    val item = state.selectedItem
                    val itemColor = state.selectedColor
                    val displayAmountStr = formatIndianMoney(item?.amountPaise ?: state.totalAmountPaise)
                    val topLabelStr = item?.name ?: if (state.splitSide == CategorySplitSide.INCOME) {
                        "Total Income"
                    } else {
                        "Total Expense"
                    }
                    val bottomPillStr = item?.percentageFormatted ?: state.compactScopeLabel

                    val metrics = rememberChordSafeDonutCenterMetrics(
                        safeCircleRadiusPx = safeCircleRadiusPx,
                        topLabelText = topLabelStr,
                        isDefaultTopLabel = item == null,
                        amountText = displayAmountStr,
                        bottomPillText = bottomPillStr,
                    )

                    Box(
                        modifier = Modifier
                            .size(metrics.safeRadiusDp * 2f)
                            .clip(CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(metrics.verticalSpacingDp),
                        ) {
                            if (item != null) {
                                Row(
                                    modifier = Modifier.widthIn(max = metrics.topMaxWidthDp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                                ) {
                                    if (itemColor != null) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(itemColor),
                                        )
                                    }
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = metrics.topFontSize,
                                        ),
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            } else {
                                Text(
                                    text = topLabelStr,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = metrics.topFontSize,
                                    ),
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.widthIn(max = metrics.topMaxWidthDp),
                                )
                            }

                            Text(
                                text = displayAmountStr,
                                style = MaterialTheme.typography.titleMedium.merge(TabularStyle).copy(
                                    fontSize = metrics.amountFontSize,
                                ),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.widthIn(max = metrics.amountMaxWidthDp),
                            )

                            val badgeBg = if (item != null) {
                                (itemColor ?: MaterialTheme.colorScheme.primary).copy(alpha = 0.18f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                            val badgeFg = if (item != null) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Surface(
                                shape = CircleShape,
                                color = badgeBg,
                                modifier = Modifier.widthIn(max = metrics.bottomMaxWidthDp),
                            ) {
                                Text(
                                    text = bottomPillStr,
                                    style = MaterialTheme.typography.labelSmall.merge(TabularStyle).copy(
                                        fontSize = metrics.bottomFontSize,
                                        letterSpacing = 0.1.sp,
                                    ),
                                    fontWeight = if (item != null) FontWeight.SemiBold else FontWeight.Medium,
                                    color = badgeFg,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }

                // Compact accessible fallback menu on long-press for selecting adjacent tiny slices
                DropdownMenu(
                    expanded = showCategoryPickerMenu,
                    onDismissRequest = { showCategoryPickerMenu = false },
                ) {
                    if (selectedCategoryId != null) {
                        DropdownMenuItem(
                            text = { Text("Show Total ($defaultTopLabel)") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            onClick = {
                                showCategoryPickerMenu = false
                                onClearCategory()
                            },
                        )
                    }
                    splits.forEach { split ->
                        val splitColor = resolveCategoryColor(split.colorIndex, split.colorHex, palette)
                        val isSelected = selectedCategoryId == split.categoryId
                        DropdownMenuItem(
                            text = {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = split.name,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "${formatIndianMoney(split.amountPaise)} · ${split.percentageFormatted}",
                                        style = MaterialTheme.typography.labelMedium.merge(TabularStyle),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(splitColor),
                                )
                            },
                            trailingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = "Selected",
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else null,
                            onClick = {
                                showCategoryPickerMenu = false
                                onSelectCategory(split.categoryId)
                            },
                        )
                    }
                }
            }
        }
    }
}
