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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.runtime.Immutable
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
import androidx.compose.runtime.State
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
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK
import com.spendtrack.app.domain.formatIndianMoney
import com.spendtrack.app.domain.formatMaskedMoney
import com.spendtrack.app.ui.animation.ChartAnimationState
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.theme.SpendTrackThemeTokens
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
internal fun expressiveCategoryPalette(isDark: Boolean): List<Color> {
    val primary = MaterialTheme.colorScheme.primary
    return remember(isDark, primary) {
        if (isDark) {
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
}

private data class DonutSliceAnimHandle(
    val arc: DonutSliceArc,
    val baseColor: Color,
    val scaleState: State<Float>,
    val alphaState: State<Float>,
)

internal fun resolveCategoryColor(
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
    amountsHiddenOverride: Boolean? = null,
) {
    val context = LocalContext.current
    val observedHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val amountsHidden = amountsHiddenOverride ?: observedHidden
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
                amountsHidden = amountsHidden,
            )
        }
    }
}

@Immutable
data class ExternalCategoryDonutConfig(
    val headerTitle: String,
    val scopeLabel: String,
    val compactScopeLabel: String,
    val splitSide: CategorySplitSide,
    val onSplitSideChange: (CategorySplitSide) -> Unit,
    val splits: List<CategorySplitItem>,
    val totalAmountPaise: Long,
    val selectedCategoryId: Long?,
    val onToggleCategory: (Long) -> Unit,
    val onSelectCategory: (Long) -> Unit,
    val onClearCategory: () -> Unit,
    val canStepBackward: Boolean,
    val canStepForward: Boolean,
    val onStepBackward: () -> Unit,
    val onStepForward: () -> Unit,
    val onHeaderTitleClick: (() -> Unit)? = null,
    val selectedPeriodPreset: SpendingChartPeriod? = null,
    val onSelectPeriodPreset: (SpendingChartPeriod) -> Unit = {},
    val hasRoundOffs: Boolean = false,
    val includeRoundOffs: Boolean = true,
    val onIncludeRoundOffsChange: (Boolean) -> Unit = {},
    val showHeaderSubtitle: Boolean = true,
    val totalUnavailable: Boolean = false,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpendingAnalyticsCard(
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    modifier: Modifier = Modifier,
    onApplyCategoryFilter: ((Long) -> Unit)? = null,
    showModeSwitcher: Boolean = true,
    showPeriodSelector: Boolean = true,
    externalDonutConfig: ExternalCategoryDonutConfig? = null,
    amountsHidden: Boolean = false,
) {
    val haptics = rememberSpendTrackHaptics()
    val hapticFeedback = LocalHapticFeedback.current
    var modeName by rememberSaveable {
        mutableStateOf(if (showModeSwitcher) SpendingChartMode.EXPENSES.name else SpendingChartMode.CATEGORIES.name)
    }
    var expensePeriodName by rememberSaveable { mutableStateOf(SpendingChartPeriod.WEEK.name) }
    var expenseOffset by rememberSaveable(expensePeriodName) { mutableIntStateOf(0) }
    var categoryPeriodName by rememberSaveable { mutableStateOf(SpendingChartPeriod.WEEK.name) }
    var categoryOffset by rememberSaveable(categoryPeriodName) { mutableIntStateOf(0) }
    var selectedExpenseIndex by remember(expensePeriodName, expenseOffset) { mutableStateOf<Int?>(null) }
    var splitSideName by rememberSaveable { mutableStateOf(CategorySplitSide.EXPENSES.name) }
    var internalSelectedCategoryId by remember(
        modeName,
        splitSideName,
        categoryPeriodName,
        categoryOffset,
    ) {
        mutableStateOf<Long?>(null)
    }
    var includeRoundOffs by rememberSaveable { mutableStateOf(true) }
    val hasInternalRoundOffs = if (externalDonutConfig != null) false else remember(transactions) { transactions.any { it.isSettlementRoundoff } }
    val effectiveIncludeRoundOffs = if (hasInternalRoundOffs) includeRoundOffs else true

    val requestedMode = runCatching { SpendingChartMode.valueOf(modeName) }.getOrDefault(SpendingChartMode.EXPENSES)
    val mode = if (!showModeSwitcher || externalDonutConfig != null) {
        SpendingChartMode.CATEGORIES
    } else {
        requestedMode
    }
    val expensePeriod = runCatching { SpendingChartPeriod.valueOf(expensePeriodName) }.getOrDefault(SpendingChartPeriod.WEEK)
    val categoryPeriod = runCatching { SpendingChartPeriod.valueOf(categoryPeriodName) }.getOrDefault(SpendingChartPeriod.WEEK)
    val internalSplitSide = runCatching { CategorySplitSide.valueOf(splitSideName) }.getOrDefault(CategorySplitSide.EXPENSES)

    val activePeriod: SpendingChartPeriod? = if (externalDonutConfig != null) {
        externalDonutConfig.selectedPeriodPreset
    } else if (mode == SpendingChartMode.CATEGORIES) {
        categoryPeriod
    } else {
        expensePeriod
    }
    val activeOffset = if (mode == SpendingChartMode.CATEGORIES) categoryOffset else expenseOffset

    val today = remember { LocalDate.now() }
    val expenseAnalytics = if (showModeSwitcher && externalDonutConfig == null) {
        remember(transactions, categories, expensePeriod, expenseOffset, today, effectiveIncludeRoundOffs) {
            SpendingChartsCalculator.computeAnalytics(
                transactions = transactions,
                categories = categories,
                period = expensePeriod,
                offset = expenseOffset,
                today = today,
                includeRoundOffs = effectiveIncludeRoundOffs,
            )
        }
    } else {
        null
    }
    val categoryAnalytics = if (externalDonutConfig == null) {
        remember(transactions, categories, categoryPeriod, categoryOffset, today, effectiveIncludeRoundOffs) {
            SpendingChartsCalculator.computeCategoryDonutData(
                transactions = transactions,
                categories = categories,
                period = categoryPeriod,
                offset = categoryOffset,
                today = today,
                includeRoundOffs = effectiveIncludeRoundOffs,
            )
        }
    } else {
        null
    }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val isTrueBlackOled = MaterialTheme.colorScheme.background.luminance() < 0.01f
    val palette = expressiveCategoryPalette(isDark)
    val reducedMotion = rememberReducedMotionEnabled()

    // When entering Categories mode while Expenses are empty and Income has data, auto-select Income once.
    LaunchedEffect(mode) {
        if (externalDonutConfig == null &&
            mode == SpendingChartMode.CATEGORIES &&
            categoryAnalytics != null &&
            categoryAnalytics.expenseTotalPaise == 0L &&
            categoryAnalytics.incomeTotalPaise > 0L &&
            internalSplitSide == CategorySplitSide.EXPENSES
        ) {
            splitSideName = CategorySplitSide.INCOME.name
        }
    }

    val splitSide = externalDonutConfig?.splitSide ?: internalSplitSide
    val categoryModeSplits = when {
        externalDonutConfig != null -> externalDonutConfig.splits
        splitSide == CategorySplitSide.INCOME -> categoryAnalytics!!.incomeSplits
        else -> categoryAnalytics!!.expenseSplits
    }
    val activeSplits = if (mode == SpendingChartMode.CATEGORIES) categoryModeSplits else emptyList()

    // Clear internal selectedCategoryId if the category no longer exists in the currently displayed split.
    LaunchedEffect(activeSplits) {
        if (externalDonutConfig == null &&
            internalSelectedCategoryId != null &&
            activeSplits.none { it.categoryId == internalSelectedCategoryId }
        ) {
            internalSelectedCategoryId = null
        }
    }

    val selectedCategoryId = externalDonutConfig?.selectedCategoryId ?: internalSelectedCategoryId
    val hasRoundOffs = externalDonutConfig?.hasRoundOffs ?: hasInternalRoundOffs
    val activeIncludeRoundOffs = externalDonutConfig?.includeRoundOffs ?: includeRoundOffs
    val showHeaderSubtitle = externalDonutConfig?.showHeaderSubtitle ?: true

    val activeHeaderTitle = when {
        externalDonutConfig != null -> externalDonutConfig.headerTitle
        mode == SpendingChartMode.CATEGORIES -> categoryAnalytics!!.headerTitle
        else -> expenseAnalytics!!.headerTitle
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
            modifier = if (mode == SpendingChartMode.CATEGORIES) {
                Modifier.padding(horizontal = 18.dp, vertical = 16.dp)
            } else {
                Modifier.padding(20.dp)
            },
            verticalArrangement = Arrangement.spacedBy(
                when {
                    mode != SpendingChartMode.CATEGORIES -> 14.dp
                    showHeaderSubtitle -> 12.dp
                    else -> 2.dp
                },
            ),
        ) {
            val modeDensity = LocalDensity.current
            // 1. Primary Mode Switcher (Expenses | Categories) - M3 Expressive Connected Button Group
            if (showModeSwitcher) {
                val modeMeasurer = rememberTextMeasurer()
                val modeStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                val modeLabelWidth = remember(modeMeasurer, modeStyle, modeDensity) {
                    with(modeDensity) {
                        SpendingChartMode.entries.maxOf {
                            modeMeasurer.measure(it.label, style = modeStyle, softWrap = false).size.width
                        }.toDp()
                    }
                }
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
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                            interactionSource = interactionSource,
                        ) {
                            BoxWithConstraints {
                                val showIcon = maxWidth >= modeLabelWidth + ToggleButtonDefaults.IconSize +
                                    ToggleButtonDefaults.IconSpacing
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (showIcon) {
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
                                    }
                                    Text(
                                        text = entry.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false,
                                        autoSize = TextAutoSize.StepBased(5.sp, 14.sp, 0.5.sp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Period Navigation Header (< Month / FY / 5-FY Range >)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val periodHeaderClick = externalDonutConfig?.onHeaderTitleClick
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val titleContainerModifier = if (periodHeaderClick != null) {
                        Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "Select time period",
                                onClick = {
                                    haptics.selection()
                                    periodHeaderClick()
                                },
                            )
                            .testTag("SpendingPeriodTrigger")
                    } else {
                        Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    }
                    AnimatedContent(
                        targetState = activeHeaderTitle,
                        transitionSpec = { SpendTrackMotion.numberTransition(reducedMotion) },
                        label = "SpendingPeriodHeaderTitle",
                        modifier = titleContainerModifier,
                    ) { titleText ->
                        val range = titleText.contains(" – ") || titleText.contains(" to ")
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            key(modeDensity) {
                                Text(
                                    text = titleText,
                                    style = MaterialTheme.typography.titleMedium.copy(lineHeight = 1.25.em),
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface,
                                    maxLines = if (range) 2 else 1,
                                    softWrap = range,
                                    autoSize = TextAutoSize.StepBased(5.sp, 16.sp, 0.5.sp),
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                            if (periodHeaderClick != null) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Select time period",
                                    tint = colors.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    val stepBackEnabled = externalDonutConfig?.canStepBackward ?: true
                    val stepForwardEnabled = externalDonutConfig?.canStepForward ?: (activeOffset < 0)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PeriodStepperButton(
                            icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "Previous",
                            enabled = stepBackEnabled,
                            containerColor = if (stepBackEnabled) pillUnselectedBg else pillUnselectedBg.copy(alpha = 0.45f),
                            contentColor = if (stepBackEnabled) colors.onSurfaceVariant else pillUnselectedText.copy(alpha = 0.35f),
                            onClick = {
                                haptics.click()
                                if (externalDonutConfig != null) {
                                    externalDonutConfig.onStepBackward()
                                } else if (mode == SpendingChartMode.CATEGORIES) {
                                    categoryOffset--
                                } else {
                                    expenseOffset--
                                }
                            },
                        )
                        PeriodStepperButton(
                            icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Next",
                            enabled = stepForwardEnabled,
                            containerColor = if (stepForwardEnabled) pillUnselectedBg else pillUnselectedBg.copy(alpha = 0.45f),
                            contentColor = if (stepForwardEnabled) colors.onSurfaceVariant else pillUnselectedText.copy(alpha = 0.35f),
                            onClick = {
                                haptics.click()
                                if (externalDonutConfig != null) {
                                    externalDonutConfig.onStepForward()
                                } else if (mode == SpendingChartMode.CATEGORIES) {
                                    categoryOffset++
                                } else {
                                    expenseOffset++
                                }
                            },
                        )
                    }
                }
                if (hasRoundOffs) {
                    FilterChip(
                        selected = !activeIncludeRoundOffs,
                        onClick = {
                            haptics.selection()
                            if (externalDonutConfig != null) {
                                externalDonutConfig.onIncludeRoundOffsChange(!activeIncludeRoundOffs)
                            } else {
                                includeRoundOffs = !includeRoundOffs
                            }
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
                                text = if (activeIncludeRoundOffs) "Incl. round-offs" else "Excl. round-offs",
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
                            animationSpec = tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
                        )
                        val exit = fadeOut(
                            animationSpec = tween(SpendTrackMotion.DurationExit, easing = SpendTrackMotion.EaseOut),
                        )
                        enter togetherWith exit
                    }
                },
                label = "SpendingChartModeTransition",
            ) { currentMode ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (currentMode) {
                        SpendingChartMode.EXPENSES -> {
                            val resolvedExpenseAnalytics = expenseAnalytics ?: return@AnimatedContent
                            val buckets = resolvedExpenseAnalytics.buckets
                            val validIdx = selectedExpenseIndex?.takeIf { it in buckets.indices }
                            val selectedBucket = validIdx?.let { buckets[it] }
                            val displayAmount = selectedBucket?.expensePaise ?: resolvedExpenseAnalytics.totalExpensePaise

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                AnimatedContent(
                                    targetState = if (resolvedExpenseAnalytics.analyticsUnavailable && !amountsHidden) {
                                        "Unavailable"
                                    } else {
                                        formatMaskedMoney(displayAmount, amountsHidden)
                                    },
                                    transitionSpec = { SpendTrackMotion.numberTransition(reducedMotion) },
                                    label = "SpendingPeriodTotalAmount",
                                ) { targetMoney ->
                                    Text(
                                        text = targetMoney,
                                        style = MaterialTheme.typography.titleLarge.merge(TabularStyle),
                                        fontWeight = FontWeight.Bold,
                                        color = if (resolvedExpenseAnalytics.analyticsUnavailable && !amountsHidden) colors.error else colors.onSurface,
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
                            val animKey = remember(
                                expensePeriod,
                                resolvedExpenseAnalytics.headerTitle,
                                resolvedExpenseAnalytics.totalExpensePaise,
                            ) {
                                "$expensePeriod-${resolvedExpenseAnalytics.headerTitle}-${resolvedExpenseAnalytics.totalExpensePaise}"
                            }

                            SmoothLineAreaChart(
                                values = values,
                                xLabels = xLabels,
                                maxValuePaise = resolvedExpenseAnalytics.maxExpenseValue,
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
                                amountsHidden = amountsHidden,
                            )
                        }

                        SpendingChartMode.CATEGORIES -> {
                            val isDonutUnavailable = when {
                                externalDonutConfig != null -> externalDonutConfig.totalUnavailable
                                splitSide == CategorySplitSide.INCOME -> categoryAnalytics!!.incomeUnavailable
                                else -> categoryAnalytics!!.expenseUnavailable
                            }
                            CategoryBreakdownDonutSection(
                                splitSide = splitSide,
                                onSplitSideChange = { newSide ->
                                    if (externalDonutConfig != null) {
                                        haptics.selection()
                                        externalDonutConfig.onSplitSideChange(newSide)
                                    } else if (splitSide != newSide) {
                                        haptics.selection()
                                        splitSideName = newSide.name
                                    }
                                },
                                splits = categoryModeSplits,
                                totalAmountPaise = when {
                                    externalDonutConfig != null -> externalDonutConfig.totalAmountPaise
                                    splitSide == CategorySplitSide.INCOME -> categoryAnalytics!!.incomeTotalPaise
                                    else -> categoryAnalytics!!.expenseTotalPaise
                                },
                                totalUnavailable = isDonutUnavailable,
                                scopeLabel = externalDonutConfig?.scopeLabel ?: categoryAnalytics!!.headerTitle,
                                compactScopeLabel = externalDonutConfig?.compactScopeLabel
                                    ?: categoryAnalytics!!.compactPillLabel,
                                selectedCategoryId = selectedCategoryId,
                                onToggleCategory = { catId ->
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (externalDonutConfig != null) {
                                        externalDonutConfig.onToggleCategory(catId)
                                    } else {
                                        internalSelectedCategoryId = if (internalSelectedCategoryId == catId) null else catId
                                    }
                                },
                                onSelectCategory = { catId ->
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (externalDonutConfig != null) {
                                        externalDonutConfig.onSelectCategory(catId)
                                    } else {
                                        internalSelectedCategoryId = catId
                                    }
                                },
                                onClearCategory = {
                                    if (selectedCategoryId != null) {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (externalDonutConfig != null) {
                                            externalDonutConfig.onClearCategory()
                                        } else {
                                            internalSelectedCategoryId = null
                                        }
                                    }
                                },
                                palette = palette,
                                isDark = isDark,
                                isTrueBlackOled = isTrueBlackOled,
                                showHeaderSubtitle = showHeaderSubtitle,
                                reducedMotion = reducedMotion,
                                amountsHidden = amountsHidden,
                            )
                        }
                    }
                }
            }

            // 4. Period Selector (Week | Month | Year) - M3 Expressive Connected Button Group
            if (showPeriodSelector) {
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
                                    if (externalDonutConfig != null) {
                                        externalDonutConfig.onSelectPeriodPreset(entry)
                                    } else if (mode == SpendingChartMode.CATEGORIES) {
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
                            contentPadding = PaddingValues(horizontal = 5.dp, vertical = 6.dp),
                            interactionSource = interactionSource,
                        ) {
                            Text(
                                text = entry.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                autoSize = TextAutoSize.StepBased(5.sp, 12.sp, 0.5.sp),
                            )
                        }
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
    val amountsHidden: Boolean = false,
    val totalUnavailable: Boolean = false,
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

private val DonutAmountStyle = TabularStyle.copy(
    fontWeight = FontWeight.Bold,
    letterSpacing = (-0.25).sp,
    lineHeight = 1.15.em,
)

@Composable
private fun CompactFlowChips(
    splitSide: CategorySplitSide,
    onSplitSideChange: (CategorySplitSide) -> Unit,
    isDark: Boolean,
    isTrueBlackOled: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val reducedMotion = rememberReducedMotionEnabled()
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
        modifier = Modifier.selectableGroup(),
        content = {
            // Child 0: Compact 34dp visible track background
            Box(
                modifier = Modifier
                    .testTag("FlowChipTrack")
                    .clip(CircleShape)
                    .background(trackColor)
                    .border(0.75.dp, trackBorderColor, CircleShape),
            )

            // Children 1..2: 48dp accessible non-overlapping touch targets around compact 32dp visual pills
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
                    animationSpec = if (reducedMotion) snap() else tween(durationMillis = SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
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
                    animationSpec = if (reducedMotion) snap() else tween(durationMillis = SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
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
                            .height(32.dp)
                            .clip(CircleShape)
                            .background(chipBg)
                            .padding(horizontal = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = chipLabel,
                            style = MaterialTheme.typography.labelMedium.copy(lineHeight = 1.2.em),
                            autoSize = TextAutoSize.StepBased(5.sp, 12.sp, 0.5.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = chipFg,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val endPadPx = 2.dp.roundToPx()
        val gapPx = 2.dp.roundToPx()
        val trackHeightPx = 34.dp.roundToPx()
        // Reserve room for both targets before measuring either label at increased font scales.
        val slotMaxWidth = ((constraints.maxWidth - 2 * endPadPx - gapPx) / 2).coerceAtLeast(48.dp.roundToPx())
        val slotConstraints = constraints.copy(minWidth = 0, minHeight = 0, maxWidth = slotMaxWidth)
        val slot0 = measurables[1].measure(slotConstraints)
        val slot1 = measurables[2].measure(slotConstraints)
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
    subtitle: String?,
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
    val hasSubtitle = !subtitle.isNullOrBlank()

    val metaWidthPx = remember(title, subtitle, hasSubtitle, titleStyle, subtitleStyle, textMeasurer, density) {
        val titleWidth = textMeasurer.measure(title, style = titleStyle, softWrap = false, maxLines = 1).size.width
        if (hasSubtitle) {
            maxOf(
                titleWidth,
                textMeasurer.measure(subtitle.orEmpty(), style = subtitleStyle, softWrap = false, maxLines = 1).size.width,
            )
        } else {
            titleWidth
        }
    }

    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            if (hasSubtitle) {
                Column(
                    modifier = Modifier.testTag("BreakdownHeaderMeta"),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = titleStyle,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = subtitle.orEmpty(),
                        style = subtitleStyle,
                        modifier = Modifier.testTag("BreakdownHeaderSubtitle"),
                    )
                }
            } else {
                Text(
                    text = title,
                    style = titleStyle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("BreakdownHeaderMeta"),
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
        val fitsHorizontally = metaWidthPx <= availableMetaWidth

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
    showHeaderSubtitle: Boolean = true,
    reducedMotion: Boolean = rememberReducedMotionEnabled(),
    amountsHidden: Boolean = false,
    totalUnavailable: Boolean = false,
) {
    val density = LocalDensity.current
    val haptics = rememberSpendTrackHaptics()

    val selectedItem = selectedCategoryId?.let { id -> splits.find { it.categoryId == id } }
    val selectedColor = selectedItem?.let { resolveCategoryColor(it.colorIndex, it.colorHex, palette) }

    Column(verticalArrangement = Arrangement.spacedBy(if (showHeaderSubtitle) 8.dp else 0.dp)) {
        ResponsiveCategoryBreakdownHeader(
            title = "Category Breakdown",
            subtitle = if (showHeaderSubtitle) scopeLabel else null,
            splitSide = splitSide,
            onSplitSideChange = onSplitSideChange,
            isDark = isDark,
            isTrueBlackOled = isTrueBlackOled,
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (showHeaderSubtitle) 2.dp else 0.dp, bottom = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            val fontScale = density.fontScale
            val preferredCanvasDp = if (fontScale > 1.15f && maxWidth >= 252.dp) 244.dp else 222.dp
            val amountStyle = MaterialTheme.typography.titleMedium.merge(DonutAmountStyle)
            val measurer = rememberTextMeasurer()
            val safetyMarginDp = 10.dp
            val wellClearance = 7.dp
            val preferredThickness = 21.dp
            // Budget for the total (the widest amount) so selection never resizes the ring.
            val minimumDiameter = remember(totalAmountPaise, amountStyle, measurer, density, amountsHidden) {
                with(density) {
                    val width = measurer.measure(
                        formatMaskedMoney(totalAmountPaise, amountsHidden),
                        style = amountStyle.copy(fontSize = 12.dp.toSp()),
                        softWrap = false,
                    ).size.width.toDp()
                    width / 0.9f + (safetyMarginDp + preferredThickness + wellClearance) * 2
                }
            }
            val canvasSizeDp = minOf(maxWidth, maxOf(preferredCanvasDp, minimumDiameter))
            val ringThicknessDp = (preferredThickness - (minimumDiameter - canvasSizeDp) / 2)
                .coerceIn(14.dp, preferredThickness)
            val radialGapDp = 2.5.dp
            val cornerRadiusDp = 5.dp
            val activeScale = 1.035f

            val canvasSizePx = with(density) { canvasSizeDp.toPx() }
            val thicknessPx = with(density) { ringThicknessDp.toPx() }
            val gapPx = with(density) { radialGapDp.toPx() }
            val safetyMarginPx = with(density) { safetyMarginDp.toPx() }
            val baseOuterRadiusPx = (canvasSizePx / 2f) - safetyMarginPx
            val baseInnerRadiusPx = (baseOuterRadiusPx - thicknessPx).coerceAtLeast(1f)
            val safeRadius = (canvasSizeDp / 2 - safetyMarginDp - ringThicknessDp - wellClearance).coerceAtLeast(1.dp)

            val isEmptyState = totalUnavailable || splits.isEmpty() || totalAmountPaise <= 0L
            val arcs = remember(splits, totalAmountPaise, baseInnerRadiusPx, gapPx, amountsHidden, totalUnavailable) {
                if (isEmptyState) {
                    emptyList()
                } else {
                    val arcSplits = if (amountsHidden) {
                        splits.map { split ->
                            split.copy(
                                amountPaise = 100L,
                                percentage = 100f / splits.size,
                                percentageFormatted = "••%",
                            )
                        }
                    } else {
                        splits
                    }
                    computeSquircleDonutArcs(
                        splits = arcSplits,
                        innerRadiusPx = baseInnerRadiusPx,
                        gapPx = gapPx,
                    )
                }
            }

            val dominantSliceColor = if (amountsHidden) {
                null
            } else {
                arcs.firstOrNull()?.let { resolveCategoryColor(it.item.colorIndex, it.item.colorHex, palette) }
            }
            val wellTopColor = MaterialTheme.colorScheme.surfaceContainerLow
            val wellBottomColor = MaterialTheme.colorScheme.surfaceContainerLowest
            val wellBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)
            val ambientTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.22f)
            val emptyTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.52f)
            val haloTintState = animateColorAsState(
                targetValue = selectedColor ?: dominantSliceColor
                    ?: if (amountsHidden) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.primary,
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
            LaunchedEffect(sweepAnimatable, isEmptyState) {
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

            val orderedArcs = remember(arcs, selectedCategoryId) {
                arcs.sortedBy { if (it.item.categoryId == selectedCategoryId) 1 else 0 }
            }
            val sliceHandles = orderedArcs.map { arc ->
                key(arc.item.categoryId) {
                    val isSelected = selectedCategoryId == arc.item.categoryId
                    val isDimmed = selectedCategoryId != null && !isSelected
                    val scaleState = animateFloatAsState(
                        targetValue = if (isSelected) activeScale else 1f,
                        animationSpec = if (reducedMotion) snap() else spring(
                            dampingRatio = 1.0f,
                            stiffness = 600f,
                        ),
                        label = "DonutSliceScale_${arc.item.categoryId}",
                    )
                    val alphaState = animateFloatAsState(
                        targetValue = if (isDimmed) 0.32f else 1f,
                        animationSpec = tween(
                            durationMillis = if (reducedMotion) SpendTrackMotion.DurationPress else 160,
                            easing = SpendTrackMotion.EaseOut,
                        ),
                        label = "DonutSliceAlpha_${arc.item.categoryId}",
                    )
                    val baseColor = resolveCategoryColor(arc.item.colorIndex, arc.item.colorHex, palette)
                    DonutSliceAnimHandle(
                        arc = arc,
                        baseColor = baseColor,
                        scaleState = scaleState,
                        alphaState = alphaState,
                    )
                }
            }

            var showCategoryPickerMenu by remember(splitSide, scopeLabel, isEmptyState) { mutableStateOf(false) }

            val currentArcs by rememberUpdatedState(arcs)
            val currentSplits by rememberUpdatedState(splits)
            val currentTotalUnavailable by rememberUpdatedState(totalUnavailable)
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
            val donutA11ySummary = remember(defaultTopLabel, totalAmountPaise, scopeLabel, splits, amountsHidden, totalUnavailable) {
                val formattedTotal = when {
                    amountsHidden -> "hidden amount"
                    totalUnavailable -> "unavailable, amounts exceed supported range"
                    else -> formatIndianMoney(if (splits.isEmpty()) 0L else totalAmountPaise)
                }
                when {
                    totalUnavailable -> "Category Breakdown for $scopeLabel, $defaultTopLabel $formattedTotal"
                    splits.isEmpty() -> "Category Breakdown for $scopeLabel, $defaultTopLabel $formattedTotal, no categories recorded"
                    else -> "Category Breakdown for $scopeLabel, $defaultTopLabel $formattedTotal, ${splits.size} categories"
                }
            }
            val donutA11yState = if (selectedItem != null) {
                if (amountsHidden) {
                    "Selected ${selectedItem.name}, hidden amount"
                } else {
                    "Selected ${selectedItem.name}, ${formatIndianMoney(selectedItem.amountPaise)}, ${selectedItem.percentageFormatted}"
                }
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
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown && !currentTotalUnavailable && currentSplits.isNotEmpty()) {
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
                        .focusable()
                        .semantics {
                            contentDescription = donutA11ySummary
                            liveRegion = LiveRegionMode.Polite
                            stateDescription = donutA11yState
                            if (!currentTotalUnavailable && currentSplits.isNotEmpty()) {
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
                                        val actionLabel = if (amountsHidden) {
                                            "Select ${split.name}"
                                        } else {
                                            "Select ${split.name}, ${split.percentageFormatted}"
                                        }
                                        add(
                                            CustomAccessibilityAction(actionLabel) {
                                                currentOnSelectCategory(split.categoryId)
                                                true
                                            },
                                        )
                                    }
                                }
                                customActions = actions
                            }
                        }
                        .pointerInput(ringThicknessDp) {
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
                                    if (!currentTotalUnavailable && currentSplits.isNotEmpty()) {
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
                            val haloStop1 = ((rInner * 0.85f) / haloOuterRadius).coerceIn(0f, 0.88f)
                            val haloStop2 = (rMid / haloOuterRadius).coerceIn(0f, 0.94f)
                            val canDrawHalo = sliceHandles.isNotEmpty() && haloOuterRadius > rInner

                            var cachedHaloTint = Color.Unspecified
                            var cachedHaloAlpha = -1f
                            var cachedHaloBrush: Brush? = null

                            val gap = radialGapDp.toPx()
                            val cornerRadius = cornerRadiusDp.toPx()
                            val sliceCount = sliceHandles.size

                            // Prebuild steady-state geometry once; during entrance frames reuse animPaths without reallocating.
                            val fullPaths = Array<Path?>(sliceCount) { i ->
                                val arc = sliceHandles[i].arc
                                if (sliceCount == 1 && arc.sweepDeg >= 359.99f) {
                                    null
                                } else {
                                    val geom = computeSquircleSectorGeometry(
                                        arc = arc,
                                        sliceCount = sliceCount,
                                        centerX = center.x,
                                        centerY = center.y,
                                        innerRadius = rInner,
                                        outerRadius = rOuter,
                                        gapPx = gap,
                                        cornerRadiusPx = cornerRadius,
                                        visibleSlotSweepDeg = arc.sweepDeg,
                                    )
                                    geom?.let { g -> Path().also { updateSquircleSectorPath(it, g) } }
                                }
                            }
                            val animPaths = Array(sliceCount) { Path() }

                            onDrawBehind {
                                val sweepProgress = if (isEmptyState) 1f else sweepAnimatable.value
                                val haloAlpha = (0.09f * sweepProgress).coerceIn(0f, 0.09f)
                                if (canDrawHalo && haloAlpha > 0f) {
                                    val haloTint = haloTintState.value
                                    val existingBrush = cachedHaloBrush
                                    val haloBrush = if (existingBrush != null && haloTint == cachedHaloTint && haloAlpha == cachedHaloAlpha) {
                                        existingBrush
                                    } else {
                                        cachedHaloTint = haloTint
                                        cachedHaloAlpha = haloAlpha
                                        Brush.radialGradient(
                                            0f to Color.Transparent,
                                            haloStop1 to haloTint.copy(alpha = haloAlpha * 0.45f),
                                            haloStop2 to haloTint.copy(alpha = haloAlpha),
                                            1f to Color.Transparent,
                                            center = center,
                                            radius = haloOuterRadius,
                                        ).also { cachedHaloBrush = it }
                                    }
                                    drawCircle(haloBrush, haloOuterRadius, center)
                                }

                                drawCircle(wellBrush, wellRadius, center)
                                drawCircle(wellBorderColor, wellRadius, center, style = borderStroke)
                                drawCircle(ambientTrackColor, rMid, center, style = ringStroke)
                                if (sliceCount == 0) drawCircle(emptyTrackColor, rMid, center, style = ringStroke)

                                if (sweepProgress >= 0.999f) {
                                    for (i in 0 until sliceCount) {
                                        val handle = sliceHandles[i]
                                        val path = fullPaths[i]
                                        if (path == null && sliceCount > 1) continue
                                        val scale = handle.scaleState.value
                                        val color = handle.baseColor.copy(alpha = handle.alphaState.value)
                                        withTransform({ scale(scaleX = scale, scaleY = scale, pivot = center) }) {
                                            if (path == null) drawCircle(color, rMid, center, style = ringStroke)
                                            else drawPath(path, color)
                                        }
                                    }
                                } else {
                                    for (i in 0 until sliceCount) {
                                        val handle = sliceHandles[i]
                                        val arc = handle.arc
                                        val visibleSweep = (360f * sweepProgress - arc.startDeg).coerceIn(0f, arc.sweepDeg)
                                        if (visibleSweep <= 0.1f) continue
                                        val drawPath: Path? = if (sliceCount == 1 && visibleSweep >= 359.99f) {
                                            null
                                        } else {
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
                                            ) ?: continue
                                            animPaths[i].also { updateSquircleSectorPath(it, geom) }
                                        }
                                        val scale = handle.scaleState.value
                                        val color = handle.baseColor.copy(alpha = handle.alphaState.value)
                                        withTransform({ scale(scaleX = scale, scaleY = scale, pivot = center) }) {
                                            if (drawPath == null) drawCircle(color, rMid, center, style = ringStroke)
                                            else drawPath(drawPath, color)
                                        }
                                    }
                                }
                            }
                        },
                )

                // Bidirectional Interactive Center Readout inside the chord-safe inscribed hole
                val centerState = DonutCenterReadoutState(
                    selectedItem = if (totalUnavailable) null else selectedItem,
                    selectedColor = if (totalUnavailable) null else selectedColor,
                    totalAmountPaise = if (isEmptyState) 0L else totalAmountPaise,
                    splitSide = splitSide,
                    scopeLabel = scopeLabel,
                    compactScopeLabel = compactScopeLabel,
                    amountsHidden = amountsHidden,
                    totalUnavailable = totalUnavailable,
                )
                AnimatedContent(
                    targetState = centerState,
                    transitionSpec = {
                        if (reducedMotion) {
                            SpendTrackMotion.reducedFadeTransition()
                        } else {
                            fadeIn(tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut)) togetherWith
                                fadeOut(tween(SpendTrackMotion.DurationExit, easing = SpendTrackMotion.EaseOut))
                        }
                    },
                    contentAlignment = Alignment.Center,
                    label = "DonutCenterMorph",
                    modifier = Modifier.testTag("DonutCenterReadout"),
                ) { state ->
                    val item = state.selectedItem
                    val itemColor = state.selectedColor
                    val displayAmountStr = when {
                        state.amountsHidden -> "₹••••"
                        state.totalUnavailable -> "Unavailable"
                        else -> formatIndianMoney(item?.amountPaise ?: state.totalAmountPaise)
                    }
                    val topLabelStr = item?.name ?: if (state.splitSide == CategorySplitSide.INCOME) {
                        "Total Income"
                    } else {
                        "Total Expense"
                    }
                    val bottomPillStr = when {
                        state.totalUnavailable && !state.amountsHidden -> "Review amounts"
                        item == null -> state.compactScopeLabel
                        state.amountsHidden -> "••%"
                        else -> item.percentageFormatted
                    }

                    // With radius r, the centred group is at most 1.26r high. At |y| <=
                    // 0.63r the chord is > 1.55r. Even with asymmetric label and badge
                    // heights, the amount stays at |y| <= 0.40r, with a chord > 1.83r.
                    // Let Text fit its actual typeface, spacing and line height in each band.
                    val outerBand = Modifier.widthIn(max = safeRadius * 1.52f)
                        .heightIn(max = safeRadius * 0.34f)
                    val labelStyle = MaterialTheme.typography.labelSmall.copy(lineHeight = 1.15.em)
                    val labelFloor = with(density) { minOf(9f, 9.dp.toSp().value).sp }
                    val amountFloor = with(density) { minOf(9.5f, 9.5.dp.toSp().value).sp }
                    // Refit all three lines when a resize and font change coincide.
                    key(safeRadius, density) {
                        Box(
                            modifier = Modifier.size(safeRadius * 2f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(minOf(4.dp, safeRadius * 0.06f)),
                            ) {
                                if (item != null) {
                                    Row(
                                        modifier = outerBand,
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
                                            modifier = Modifier.width(IntrinsicSize.Max),
                                            style = labelStyle,
                                            fontSize = with(density) { minOf(11.5f, (safeRadius * 0.25f).toSp().value).sp },
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                } else {
                                    Text(
                                        text = topLabelStr,
                                        style = labelStyle,
                                        autoSize = TextAutoSize.StepBased(labelFloor, 11.5.sp, 0.5.sp),
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        textAlign = TextAlign.Center,
                                        modifier = outerBand,
                                    )
                                }

                                Text(
                                    text = displayAmountStr,
                                    style = amountStyle,
                                    autoSize = if (displayAmountStr == "₹••••") {
                                        null
                                    } else {
                                        TextAutoSize.StepBased(amountFloor, 20.sp, 0.25.sp)
                                    },
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.widthIn(max = safeRadius * 1.8f)
                                        .heightIn(max = safeRadius * 0.46f),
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
                                // A passive badge must not intercept taps intended for the centre well.
                                Box(outerBand.background(badgeBg, CircleShape)) {
                                    Text(
                                        text = bottomPillStr,
                                        style = labelStyle.merge(TabularStyle).copy(letterSpacing = 0.1.sp),
                                        autoSize = TextAutoSize.StepBased(labelFloor, 11.sp, 0.5.sp),
                                        fontWeight = if (item != null) FontWeight.SemiBold else FontWeight.Medium,
                                        color = badgeFg,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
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
                                Column(Modifier.padding(vertical = 6.dp)) {
                                    Text(
                                        text = split.name,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                    Text(
                                        text = if (amountsHidden) {
                                            HIDDEN_AMOUNT_MASK
                                        } else {
                                            "${formatIndianMoney(split.amountPaise)} · ${split.percentageFormatted}"
                                        },
                                        style = MaterialTheme.typography.labelMedium.merge(TabularStyle),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
