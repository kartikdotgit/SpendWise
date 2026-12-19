package com.spendtrack.app.ui.spending

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spendtrack.app.domain.checkedAbsOrNull
import com.spendtrack.app.domain.money
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import com.spendtrack.app.ui.components.isolateHorizontalCarouselGestures
import com.spendtrack.app.ui.components.rememberIsTrueBlackOled
import com.spendtrack.app.ui.components.spendTrackTonalBorder
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import java.time.LocalDate
import kotlin.math.abs

private val PeriodSheetShape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)

internal fun formatPeriodOptionAmount(
    totalPaise: Long,
    kindMode: SpendingKindMode,
    amountsHidden: Boolean,
    totalUnavailable: Boolean = false,
): String {
    if (amountsHidden) return "₹••••"
    if (totalUnavailable) return "Unavailable"
    val absTotal = checkedAbsOrNull(totalPaise) ?: return "Unavailable"
    return if (kindMode == SpendingKindMode.ALL && totalPaise != 0L) {
        val sign = if (totalPaise > 0L) "+" else "−"
        "$sign${money(absTotal)}"
    } else {
        money(absTotal)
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
    today: LocalDate = LocalDate.now(),
    isUpdating: Boolean = false,
    onSelectPeriod: (SpendingPeriodFilter) -> Unit,
    onOpenCustomRange: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Expanded,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = PeriodSheetShape,
        containerColor = colors.surfaceContainerLow,
        dragHandle = { SpendingSheetDragHandle() },
    ) {
        SpendingPeriodSheetContent(
            options = options,
            currentPeriod = currentPeriod,
            kindMode = kindMode,
            hasActiveSecondaryOrSearchFilters = hasActiveSecondaryOrSearchFilters,
            amountsHidden = amountsHidden,
            today = today,
            isUpdating = isUpdating,
            onSelectPeriod = onSelectPeriod,
            onOpenCustomRange = onOpenCustomRange,
            onDismiss = onDismiss,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun SpendingPeriodSheetContent(
    options: List<PeriodOptionSummary>,
    currentPeriod: SpendingPeriodFilter,
    kindMode: SpendingKindMode,
    hasActiveSecondaryOrSearchFilters: Boolean,
    amountsHidden: Boolean,
    today: LocalDate = LocalDate.now(),
    isUpdating: Boolean = false,
    onSelectPeriod: (SpendingPeriodFilter) -> Unit,
    onOpenCustomRange: () -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val isOled = rememberIsTrueBlackOled()
    val reducedMotion = rememberReducedMotionEnabled()
    val fontScale = LocalDensity.current.fontScale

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

    val selectedIndex = remember(options, currentPeriod) {
        options.indexOfFirst { it.filter == currentPeriod || it.isSelected }
    }
    val deckState = rememberLazyListState()
    var hasInitialPreScrolled by remember { mutableStateOf(false) }
    LaunchedEffect(options.size, selectedIndex, reducedMotion) {
        if (options.isNotEmpty() && selectedIndex >= 0) {
            if (!hasInitialPreScrolled || reducedMotion) {
                deckState.scrollToItem(selectedIndex)
                hasInitialPreScrolled = true
            } else {
                deckState.animateScrollToItem(selectedIndex)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 18.dp)
            .testTag("SpendingPeriodBottomSheet"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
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
                    text = "Select Time Period",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 24.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = colors.onSurface,
                )
                Text(
                    text = scopeSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            val closeInteraction = remember { MutableInteractionSource() }
            FilledTonalIconButton(
                onClick = { haptics.click(); onDismiss() },
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = colors.surfaceContainerHigh,
                    contentColor = colors.onSurfaceVariant,
                ),
                interactionSource = closeInteraction,
                modifier = Modifier
                    .size(48.dp)
                    .pressScale(closeInteraction, targetScale = SpendTrackMotion.ScaleIcon),
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close period selector")
            }
        }

        if (isUpdating) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .testTag("SpendingPeriodUpdatingIndicator"),
            )
        }

        // Zone A — Horizontal Snap Deck
        val snapBehavior = rememberSnapFlingBehavior(
            lazyListState = deckState,
            snapPosition = SnapPosition.Start,
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val cardWidth = if (fontScale >= 1.4f) {
                minOf((maxWidth - 48.dp).coerceAtLeast(180.dp), 248.dp)
            } else {
                minOf((maxWidth - 48.dp).coerceAtLeast(180.dp), 202.dp)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .isolateHorizontalCarouselGestures()
            ) {
                LazyRow(
                    state = deckState,
                    flingBehavior = snapBehavior,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .selectableGroup()
                        .testTag("SpendingPeriodList"),
                ) {
                    itemsIndexed(options, key = { _, option -> option.id }, contentType = { _, _ -> "period_deck_card" }) { index, option ->
                        PeriodSnapDeckCard(
                            option = option,
                            index = index,
                            selected = option.filter == currentPeriod || option.isSelected,
                            kindMode = kindMode,
                            amountsHidden = amountsHidden,
                            today = today,
                            isOled = isOled,
                            reducedMotion = reducedMotion,
                            modifier = Modifier.width(cardWidth),
                            onClick = {
                                haptics.selection()
                                onSelectPeriod(option.filter)
                                onDismiss()
                            },
                        )
                    }
                }
            }
        }

        // Zone B — Quick Switch
        val quickSwitchOptions = remember(options, today) {
            val presetFilters = listOf(
                SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.MONTH, 0),
                SpendingPeriodFilter.Last7Days,
                SpendingPeriodFilter.Last30Days,
                SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.WEEK, 0),
                SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.YEAR, 0),
                SpendingPeriodFilter.AllDates,
            )
            presetFilters.mapNotNull { targetFilter ->
                options.firstOrNull { it.filter == targetFilter }
                    ?: if (options.isEmpty()) {
                        PeriodOptionSummary(
                            id = "fallback_${targetFilter.toPersistedString()}",
                            label = targetFilter.headerTitle(today),
                            filter = targetFilter,
                            transactionCount = 0,
                            totalAmountPaise = 0L,
                            isSelected = targetFilter == currentPeriod,
                        )
                    } else null
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "QUICK SWITCH",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                ),
                color = colors.onSurfaceVariant,
            )
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                quickSwitchOptions.forEach { option ->
                    val selected = option.filter == currentPeriod || option.isSelected
                    PeriodQuickSwitchChip(
                        label = option.filter.quickSwitchLabel(today),
                        selected = selected,
                        isOled = isOled,
                        reducedMotion = reducedMotion,
                        testTag = "PeriodQuickChip_${option.filter.toPersistedString()}",
                        onClick = {
                            haptics.selection()
                            onSelectPeriod(option.filter)
                            onDismiss()
                        },
                    )
                }
            }
        }

        // Zone C — Spend Distribution
        SpendDistributionCard(
            options = options,
            currentPeriod = currentPeriod,
            kindMode = kindMode,
            amountsHidden = amountsHidden,
            today = today,
            reducedMotion = reducedMotion,
            onSelectOption = { option ->
                haptics.selection()
                onSelectPeriod(option.filter)
                onDismiss()
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )

        // Zone D — Custom Date Range
        val customActive = currentPeriod is SpendingPeriodFilter.CustomRange
        val customLabel = (currentPeriod as? SpendingPeriodFilter.CustomRange)?.headerTitle(today)
            ?: "Pick start & end dates"
        val customInteraction = remember { MutableInteractionSource() }
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .defaultMinSize(minHeight = 64.dp)
                .pressScale(customInteraction, targetScale = SpendTrackMotion.ScaleRow)
                .clip(RoundedCornerShape(26.dp))
                .clickable(
                    role = Role.Button,
                    interactionSource = customInteraction,
                    indication = null,
                    onClick = {
                        haptics.click()
                        onDismiss()
                        onOpenCustomRange()
                    },
                )
                .testTag("SpendingCustomRangeButton"),
            shape = RoundedCornerShape(26.dp),
            color = colors.tertiaryContainer,
            contentColor = colors.onTertiaryContainer,
            border = if (customActive) {
                BorderStroke(1.5.dp, colors.tertiary)
            } else if (isOled) {
                BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.35f))
            } else null,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.tertiary.copy(alpha = 0.16f),
                    contentColor = colors.onTertiaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarToday,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "CUSTOM RANGE",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                        ),
                        color = colors.onTertiaryContainer.copy(alpha = 0.82f),
                    )
                    Text(
                        text = customLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onTertiaryContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = colors.tertiary,
                    contentColor = colors.onTertiary,
                ) {
                    Text(
                        text = "Set",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}

private val PeriodDeckUnselectedShape = RoundedCornerShape(30.dp)
private val PeriodDeckSelectedShape = RoundedCornerShape(
    topStart = 36.dp,
    topEnd = 20.dp,
    bottomStart = 20.dp,
    bottomEnd = 36.dp,
)

@Composable
private fun PeriodSnapDeckCard(
    option: PeriodOptionSummary,
    index: Int,
    selected: Boolean,
    kindMode: SpendingKindMode,
    amountsHidden: Boolean,
    today: LocalDate,
    isOled: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }

    val selectionProgress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
        label = "PeriodDeckSelection",
    )
    val liftPx = with(LocalDensity.current) { (-4).dp.toPx() }
    val animScale = if (reducedMotion) 1f else 1f + 0.02f * selectionProgress
    val animLift = if (reducedMotion) 0f else liftPx * selectionProgress

    val containerColor: Color
    val contentColor: Color
    when {
        selected -> {
            containerColor = colors.primary
            contentColor = colors.onPrimary
        }
        index % 3 == 0 -> {
            containerColor = colors.surfaceContainerHigh
            contentColor = colors.onSurface
        }
        index % 3 == 1 -> {
            containerColor = colors.secondaryContainer
            contentColor = colors.onSecondaryContainer
        }
        else -> {
            containerColor = colors.tertiaryContainer
            contentColor = colors.onTertiaryContainer
        }
    }

    val shape = when {
        selectionProgress <= 0.001f -> PeriodDeckUnselectedShape
        selectionProgress >= 0.999f -> PeriodDeckSelectedShape
        else -> {
            val outer = 30.dp + 6.dp * selectionProgress
            val inner = 30.dp - 10.dp * selectionProgress
            RoundedCornerShape(
                topStart = outer,
                topEnd = inner,
                bottomStart = inner,
                bottomEnd = outer,
            )
        }
    }
    val amountFormatted = formatPeriodOptionAmount(option.totalAmountPaise, kindMode, amountsHidden, option.totalUnavailable)
    val countNoun = if (option.transactionCount == 1) "1 transaction" else "${option.transactionCount} transactions"
    val dateBounds = remember(option.filter, today) { option.filter.dateBoundsLabel(today) }
    val kicker = remember(option.filter) { option.filter.classificationKicker() }

    Surface(
        modifier = modifier
            .heightIn(min = 172.dp)
            .graphicsLayer {
                scaleX = animScale
                scaleY = animScale
                translationY = animLift
            }
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleButton)
            .clip(shape)
            .clickable(
                role = Role.RadioButton,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .semantics { this.selected = selected }
            .testTag("PeriodDeckCard_${option.filter.toPersistedString()}"),
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        shadowElevation = if (selected) 6.dp else 0.dp,
        border = if (!selected && isOled) {
            BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.35f))
        } else null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = kicker,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp,
                ),
                color = contentColor.copy(alpha = 0.76f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = option.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = amountFormatted,
                style = MaterialTheme.typography.headlineSmall.tabular().copy(
                    fontWeight = FontWeight.ExtraBold,
                ),
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 22.sp, stepSize = 0.5.sp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = dateBounds,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.80f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = countNoun,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PeriodQuickSwitchChip(
    label: String,
    selected: Boolean,
    isOled: Boolean,
    reducedMotion: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val cornerRadius by animateDpAsState(
        targetValue = if (selected) 24.dp else 14.dp,
        animationSpec = if (reducedMotion) snap() else tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
        label = "QuickSwitchCorner",
    )
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleButton)
            .clip(shape)
            .clickable(
                role = Role.RadioButton,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .semantics { this.selected = selected }
            .testTag(testTag),
        shape = shape,
        color = if (selected) colors.primaryContainer else colors.surfaceContainer,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
        border = when {
            selected -> BorderStroke(1.5.dp, colors.primary)
            isOled -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.42f))
            else -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.30f))
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AnimatedVisibility(
                visible = selected,
                enter = if (reducedMotion) fadeIn(snap()) else fadeIn(tween(120, easing = SpendTrackMotion.EaseOut)),
                exit = if (reducedMotion) fadeOut(snap()) else fadeOut(tween(80, easing = SpendTrackMotion.EaseOut)),
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = colors.onPrimaryContainer,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun SpendDistributionCard(
    options: List<PeriodOptionSummary>,
    currentPeriod: SpendingPeriodFilter,
    kindMode: SpendingKindMode,
    amountsHidden: Boolean,
    today: LocalDate,
    reducedMotion: Boolean,
    onSelectOption: (PeriodOptionSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val activeOption = options.firstOrNull { it.filter == currentPeriod || it.isSelected }
    val activeLabel = activeOption?.label ?: currentPeriod.headerTitle(today)
    val activeAmountText = if (amountsHidden) {
        "₹••••"
    } else if (activeOption != null) {
        formatPeriodOptionAmount(activeOption.totalAmountPaise, kindMode, amountsHidden = false, totalUnavailable = activeOption.totalUnavailable)
    } else {
        "—"
    }
    val maxMagnitude = remember(options) {
        options.filterNot { it.totalUnavailable }
            .mapNotNull { checkedAbsOrNull(it.totalAmountPaise) }
            .maxOrNull() ?: 0L
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainer,
        border = spendTrackTonalBorder(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                        text = "Spend Distribution",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                    Text(
                        text = activeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = activeAmountText,
                    style = MaterialTheme.typography.titleMedium.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = colors.primary,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            if (options.isNotEmpty()) {
                val selectedBarIndex = options.indexOfFirst { it.filter == currentPeriod || it.isSelected }
                val barRowState = rememberLazyListState()
                LaunchedEffect(selectedBarIndex, options.size, reducedMotion) {
                    if (selectedBarIndex >= 0) {
                        if (reducedMotion) barRowState.scrollToItem(selectedBarIndex)
                        else barRowState.animateScrollToItem(selectedBarIndex)
                    }
                }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val slotWidth = 52.dp
                    val gap = 6.dp
                    val fitsWithoutScroll = (options.size * slotWidth.value + (options.size - 1).coerceAtLeast(0) * gap.value) <= maxWidth.value
                    if (fitsWithoutScroll) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            options.forEach { option ->
                                DistributionBarItem(
                                    option = option,
                                    selected = option.filter == currentPeriod || option.isSelected,
                                    maxMagnitude = maxMagnitude,
                                    kindMode = kindMode,
                                    amountsHidden = amountsHidden,
                                    today = today,
                                    reducedMotion = reducedMotion,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onSelectOption(option) },
                                )
                            }
                        }
                    } else {
                        LazyRow(
                            state = barRowState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(gap),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            itemsIndexed(options, key = { _, o -> "bar_${o.id}" }, contentType = { _, _ -> "period_bar_item" }) { _, option ->
                                DistributionBarItem(
                                    option = option,
                                    selected = option.filter == currentPeriod || option.isSelected,
                                    maxMagnitude = maxMagnitude,
                                    kindMode = kindMode,
                                    amountsHidden = amountsHidden,
                                    today = today,
                                    reducedMotion = reducedMotion,
                                    modifier = Modifier.width(slotWidth),
                                    onClick = { onSelectOption(option) },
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
private fun DistributionBarItem(
    option: PeriodOptionSummary,
    selected: Boolean,
    maxMagnitude: Long,
    kindMode: SpendingKindMode,
    amountsHidden: Boolean,
    today: LocalDate,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val targetHeight = when {
        amountsHidden -> if (selected) 22.dp else 14.dp
        option.totalUnavailable || maxMagnitude <= 0L -> 8.dp
        else -> {
            val absAmt = checkedAbsOrNull(option.totalAmountPaise) ?: 0L
            val fraction = (absAmt.toFloat() / maxMagnitude.toFloat()).coerceIn(0f, 1f)
            (8f + (36f * fraction)).dp.coerceIn(8.dp, 44.dp)
        }
    }
    val barHeight by animateDpAsState(
        targetValue = targetHeight,
        animationSpec = if (reducedMotion) snap() else tween(SpendTrackMotion.DurationDialog, easing = SpendTrackMotion.EaseOut),
        label = "DistributionBarHeight",
    )
    val barShape = if (selected) {
        RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(6.dp)
    }
    val formattedAmount = formatPeriodOptionAmount(option.totalAmountPaise, kindMode, amountsHidden, option.totalUnavailable)
    val a11yAmount = if (amountsHidden) "hidden amount" else formattedAmount
    val a11yCount = if (option.transactionCount == 1) "1 transaction" else "${option.transactionCount} transactions"
    val a11ySelected = if (selected) "Selected" else "Not selected"
    val shortLabel = remember(option.filter, today) { option.filter.shortChartLabel(today) }

    Column(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 68.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics {
                this.selected = selected
                contentDescription = "${option.label}, $a11yAmount, $a11yCount, $a11ySelected"
            }
            .padding(vertical = 4.dp, horizontal = 2.dp)
            .testTag("PeriodSparkBar_${option.filter.toPersistedString()}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .height(barHeight),
                shape = barShape,
                color = if (selected) colors.primary else colors.surfaceContainerHighest,
            ) {}
        }
        Text(
            text = shortLabel,
            style = MaterialTheme.typography.labelSmall.tabular(),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.primary else colors.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
