package com.spendtrack.app.ui.spending

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.star
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.domain.formatPaiseInput
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.charts.expressiveCategoryPalette
import com.spendtrack.app.ui.charts.resolveCategoryColor
import com.spendtrack.app.ui.components.rememberIsTrueBlackOled
import com.spendtrack.app.ui.components.spendTrackTonalBorder
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

private val SpendingSheetShape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)

private val FilterCountStarburstPolygon: RoundedPolygon by lazy {
    RoundedPolygon.star(
        numVerticesPerRadius = 16,
        innerRadius = 0.80f,
        rounding = CornerRounding(0.32f),
        innerRounding = CornerRounding(0.32f),
    ).normalized()
}

@Composable
internal fun SpendingSheetDragHandle() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
            .semantics { contentDescription = "Drag handle" },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.size(width = 36.dp, height = 4.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.40f),
        ) {}
    }
}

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

private fun formatSliderPaiseText(paise: Long): String =
    if (paise % 100L == 0L) (paise / 100L).toString() else formatPaiseInput(paise)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SpendingFiltersBottomSheet(
    filterState: SpendingFilterState,
    accounts: List<AccountEntity>,
    accountMatchCounts: Map<Long, Int>,
    matchingTransactionCount: Int,
    hasRoundOffs: Boolean,
    expenseScopeCount: Int = matchingTransactionCount,
    onSelectKindMode: (SpendingKindMode) -> Unit,
    onToggleAccount: (Long) -> Unit,
    onAmountRangeChange: (TransactionAmountRange) -> Unit,
    onIncludeRoundOffsChange: (Boolean) -> Unit,
    onResetSecondaryFilters: () -> Unit,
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
        shape = SpendingSheetShape,
        containerColor = colors.surfaceContainerLow,
        dragHandle = { SpendingSheetDragHandle() },
    ) {
        SpendingFiltersSheetContent(
            filterState = filterState,
            accounts = accounts,
            accountMatchCounts = accountMatchCounts,
            matchingTransactionCount = matchingTransactionCount,
            hasRoundOffs = hasRoundOffs,
            expenseScopeCount = expenseScopeCount,
            onSelectKindMode = onSelectKindMode,
            onToggleAccount = onToggleAccount,
            onAmountRangeChange = onAmountRangeChange,
            onIncludeRoundOffsChange = onIncludeRoundOffsChange,
            onResetSecondaryFilters = onResetSecondaryFilters,
            onDismiss = onDismiss,
        )
    }
}

@Stable
private class AmountRangeDraftState(
    initialRange: TransactionAmountRange,
    initialMinText: String = initialRange.minimumPaise?.let(::formatPaiseInput).orEmpty(),
    initialMaxText: String = initialRange.maximumPaise?.let(::formatPaiseInput).orEmpty(),
    initialHasTypedCustomBounds: Boolean = false,
) {
    var draftAmountRange by mutableStateOf(initialRange)
    var draftSliderBounds by mutableStateOf(spendingAmountRangeToSliderBounds(initialRange))
    var minText by mutableStateOf(initialMinText)
    var maxText by mutableStateOf(initialMaxText)
    var hasTypedCustomBounds by mutableStateOf(initialHasTypedCustomBounds)
    var rangeValidation by mutableStateOf(validateCustomAmountRange(initialMinText, initialMaxText))
    var isDraggingSlider by mutableStateOf(false)
        private set

    private var dragBaseRange: TransactionAmountRange? = null
    private var dragBaseBounds: ClosedFloatingPointRange<Float> = 0f..1f
    private var dragStartMoved = false
    private var dragEndMoved = false

    val hasDirtyOrActive by derivedStateOf {
        draftAmountRange.isActive ||
            hasTypedCustomBounds ||
            minText.isNotBlank() ||
            maxText.isNotBlank() ||
            !rangeValidation.isValid
    }

    val selectedPreset by derivedStateOf {
        if (hasTypedCustomBounds) null else SpendingAmountPreset.matchingPreset(draftAmountRange)
    }

    fun syncExternal(externalRange: TransactionAmountRange) {
        draftAmountRange = externalRange
        draftSliderBounds = spendingAmountRangeToSliderBounds(externalRange)
        dragBaseRange = null
        dragStartMoved = false
        dragEndMoved = false
        isDraggingSlider = false
        val currentValid = validateCustomAmountRange(minText, maxText)
        if (!currentValid.isValid || currentValid.range != externalRange) {
            minText = externalRange.minimumPaise?.let(::formatPaiseInput).orEmpty()
            maxText = externalRange.maximumPaise?.let(::formatPaiseInput).orEmpty()
            rangeValidation = validateCustomAmountRange(minText, maxText)
            if (!externalRange.isActive) {
                hasTypedCustomBounds = false
            }
        }
    }

    fun selectPreset(preset: SpendingAmountPreset): TransactionAmountRange {
        hasTypedCustomBounds = false
        dragBaseRange = null
        dragStartMoved = false
        dragEndMoved = false
        isDraggingSlider = false
        val r = preset.range
        draftAmountRange = r
        draftSliderBounds = spendingAmountRangeToSliderBounds(r)
        minText = r.minimumPaise?.let(::formatPaiseInput).orEmpty()
        maxText = r.maximumPaise?.let(::formatPaiseInput).orEmpty()
        rangeValidation = validateCustomAmountRange(minText, maxText)
        return r
    }

    fun onSliderValueChange(nextRange: ClosedFloatingPointRange<Float>) {
        val base = dragBaseRange ?: draftAmountRange.also {
            dragBaseRange = it
            dragBaseBounds = draftSliderBounds
            dragStartMoved = false
            dragEndMoved = false
        }
        isDraggingSlider = true
        if (abs(nextRange.start - dragBaseBounds.start) > 0.004f) {
            dragStartMoved = true
        }
        if (abs(nextRange.endInclusive - dragBaseBounds.endInclusive) > 0.004f) {
            dragEndMoved = true
        }
        val resolved = sliderBoundsToAmountRange(
            startPos = nextRange.start,
            endPos = nextRange.endInclusive,
            previousRange = base,
            startMoved = dragStartMoved,
            endMoved = dragEndMoved,
        )
        draftSliderBounds = nextRange
        draftAmountRange = resolved
        hasTypedCustomBounds = false
    }

    fun finishSliderDrag(): TransactionAmountRange {
        val pending = draftAmountRange
        dragBaseRange = null
        dragStartMoved = false
        dragEndMoved = false
        isDraggingSlider = false
        val nextMin = pending.minimumPaise?.let(::formatSliderPaiseText).orEmpty()
        val nextMax = pending.maximumPaise?.let(::formatSliderPaiseText).orEmpty()
        if (minText != nextMin) minText = nextMin
        if (maxText != nextMax) maxText = nextMax
        rangeValidation = AmountRangeValidationResult(isValid = true, range = pending)
        return pending
    }

    fun onCustomTextChange(newMin: String, newMax: String): TransactionAmountRange? {
        isDraggingSlider = false
        dragBaseRange = null
        minText = newMin
        maxText = newMax
        hasTypedCustomBounds = newMin.isNotBlank() || newMax.isNotBlank()
        val validation = validateCustomAmountRange(newMin, newMax)
        rangeValidation = validation
        return if (validation.isValid) {
            draftAmountRange = validation.range
            draftSliderBounds = spendingAmountRangeToSliderBounds(validation.range)
            validation.range
        } else {
            null
        }
    }

    fun reset() {
        isDraggingSlider = false
        dragBaseRange = null
        dragStartMoved = false
        dragEndMoved = false
        minText = ""
        maxText = ""
        hasTypedCustomBounds = false
        draftAmountRange = TransactionAmountRange()
        draftSliderBounds = 0f..1f
        rangeValidation = validateCustomAmountRange("", "")
    }

    companion object {
        val Saver = listSaver<AmountRangeDraftState, String>(
            save = { state ->
                listOf(
                    state.draftAmountRange.minimumPaise?.toString().orEmpty(),
                    state.draftAmountRange.maximumPaise?.toString().orEmpty(),
                    state.minText,
                    state.maxText,
                    state.hasTypedCustomBounds.toString(),
                )
            },
            restore = { saved ->
                val minP = saved.getOrNull(0)?.toLongOrNull()
                val maxP = saved.getOrNull(1)?.toLongOrNull()
                AmountRangeDraftState(
                    initialRange = TransactionAmountRange(minP, maxP),
                    initialMinText = saved.getOrNull(2).orEmpty(),
                    initialMaxText = saved.getOrNull(3).orEmpty(),
                    initialHasTypedCustomBounds = saved.getOrNull(4)?.toBooleanStrictOrNull() ?: false,
                )
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun SpendingFiltersSheetContent(
    filterState: SpendingFilterState,
    accounts: List<AccountEntity>,
    accountMatchCounts: Map<Long, Int>,
    matchingTransactionCount: Int,
    hasRoundOffs: Boolean,
    expenseScopeCount: Int = matchingTransactionCount,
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
    val reducedMotion = rememberReducedMotionEnabled()
    val fontScale = LocalDensity.current.fontScale
    val coroutineScope = rememberCoroutineScope()

    val amountDraft = rememberSaveable(saver = AmountRangeDraftState.Saver) {
        AmountRangeDraftState(filterState.amountRange)
    }

    // Synchronize local draft state only when external filterState.amountRange changes;
    // never emit onAmountRangeChange back from this sync effect.
    LaunchedEffect(filterState.amountRange) {
        amountDraft.syncExternal(filterState.amountRange)
    }

    val nonCashCount = accountMatchCounts[NON_CASH_ACCOUNT_FILTER_ID] ?: 0

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .testTag("SpendingFiltersBottomSheet"),
    ) {
        // A. Sheet Header
        FiltersSheetHeader(
            matchingTransactionCount = matchingTransactionCount,
            isOled = isOled,
            reducedMotion = reducedMotion,
            onClose = {
                haptics.click()
                onDismiss()
            },
        )

        // Scrollable Body
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // B. Asymmetric Transaction Scope Bento
            ScopeBentoSection(
                activeKindMode = filterState.kindMode,
                expenseScopeCount = expenseScopeCount,
                isOled = isOled,
                reducedMotion = reducedMotion,
                fontScale = fontScale,
                onSelectKindMode = { mode ->
                    haptics.selection()
                    onSelectKindMode(mode)
                },
            )

            // C. Accounts & Payment Methods
            AccountsFilterSection(
                accounts = accounts,
                selectedAccountIds = filterState.selectedAccountIds,
                accountMatchCounts = accountMatchCounts,
                nonCashCount = nonCashCount,
                isOled = isOled,
                reducedMotion = reducedMotion,
                onToggleAccount = { id ->
                    haptics.selection()
                    onToggleAccount(id)
                },
            )

            // D. Amount Range Tonal Card
            AmountRangeCardSection(
                amountDraft = amountDraft,
                hasRoundOffs = hasRoundOffs,
                includeRoundOffs = filterState.includeRoundOffs,
                isOled = isOled,
                reducedMotion = reducedMotion,
                fontScale = fontScale,
                onSelectPreset = { preset ->
                    haptics.selection()
                    onAmountRangeChange(amountDraft.selectPreset(preset))
                },
                onSliderValueChange = { nextRange ->
                    amountDraft.onSliderValueChange(nextRange)
                },
                onSliderValueChangeFinished = {
                    val pending = amountDraft.finishSliderDrag()
                    if (pending != filterState.amountRange) {
                        haptics.selection()
                        onAmountRangeChange(pending)
                    }
                },
                onCustomTextChange = { newMin, newMax ->
                    amountDraft.onCustomTextChange(newMin, newMax)?.let(onAmountRangeChange)
                },
                onToggleRoundOffs = {
                    haptics.selection()
                    onIncludeRoundOffsChange(!filterState.includeRoundOffs)
                },
            )
        }

        // E. Sticky Footer
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.35f))
        val resetSpin = remember { Animatable(0f) }
        val resetInteraction = remember { MutableInteractionSource() }
        val applyInteraction = remember { MutableInteractionSource() }
        val hasSecondaryResettable by remember(filterState.selectedAccountIds, filterState.amountRange, amountDraft) {
            derivedStateOf {
                filterState.selectedAccountIds.isNotEmpty() ||
                    filterState.amountRange.isActive ||
                    amountDraft.hasDirtyOrActive
            }
        }
        val isApplyEnabled by remember(amountDraft) {
            derivedStateOf { amountDraft.rangeValidation.isValid }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(
                onClick = {
                    haptics.selection()
                    if (!reducedMotion) {
                        coroutineScope.launch {
                            resetSpin.animateTo(
                                targetValue = resetSpin.value + 360f,
                                animationSpec = tween(durationMillis = 320, easing = SpendTrackMotion.EaseOut),
                            )
                        }
                    }
                    amountDraft.reset()
                    onResetSecondaryFilters()
                },
                enabled = hasSecondaryResettable,
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = colors.surfaceContainerHigh,
                    contentColor = colors.onSurface,
                ),
                interactionSource = resetInteraction,
                modifier = Modifier
                    .size(56.dp)
                    .pressScale(resetInteraction, targetScale = SpendTrackMotion.ScaleIcon)
                    .testTag("SpendingFiltersReset"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Reset filters",
                    modifier = Modifier.graphicsLayer { rotationZ = resetSpin.value },
                )
            }

            Button(
                onClick = {
                    haptics.confirm()
                    if (amountDraft.isDraggingSlider) {
                        amountDraft.finishSliderDrag()
                    }
                    if (amountDraft.rangeValidation.isValid && amountDraft.draftAmountRange != filterState.amountRange) {
                        onAmountRangeChange(amountDraft.draftAmountRange)
                    }
                    onDismiss()
                },
                enabled = isApplyEnabled,
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                interactionSource = applyInteraction,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .pressScale(applyInteraction, targetScale = SpendTrackMotion.ScaleButton)
                    .testTag("SpendingFiltersApply"),
            ) {
                Text(
                    text = "Apply Filters ($matchingTransactionCount)",
                    style = MaterialTheme.typography.titleSmall.tabular(),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FiltersSheetHeader(
    matchingTransactionCount: Int,
    isOled: Boolean,
    reducedMotion: Boolean,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val badgeRotation = remember { Animatable(0f) }
    val badgeScale = remember { Animatable(1f) }
    var lastObservedCount by remember { mutableIntStateOf(matchingTransactionCount) }
    var rotationStep by remember { mutableIntStateOf(0) }

    LaunchedEffect(matchingTransactionCount, reducedMotion) {
        if (matchingTransactionCount != lastObservedCount) {
            lastObservedCount = matchingTransactionCount
            if (reducedMotion) {
                badgeRotation.snapTo(0f)
                badgeScale.snapTo(1f)
            } else {
                rotationStep += 1
                badgeScale.snapTo(1.12f)
                coroutineScope {
                    launch {
                        badgeRotation.animateTo(
                            targetValue = rotationStep * 90f,
                            animationSpec = tween(durationMillis = 220, easing = SpendTrackMotion.EaseOut),
                        )
                    }
                    launch {
                        badgeScale.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
                        )
                    }
                }
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Filters",
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 32.sp,
                    lineHeight = 36.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.6).sp,
                ),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Surface(
                modifier = Modifier
                    .size(40.dp)
                    .graphicsLayer {
                        rotationZ = badgeRotation.value
                        scaleX = badgeScale.value
                        scaleY = badgeScale.value
                    }
                    .semantics {
                        contentDescription = "$matchingTransactionCount matching transactions"
                    }
                    .testTag("FilterLiveCountBadge"),
                shape = FilterCountStarburstPolygon.toShape(),
                color = colors.tertiaryContainer,
                contentColor = colors.onTertiaryContainer,
                border = if (isOled) {
                    BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f))
                } else null,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = matchingTransactionCount.toString(),
                        style = MaterialTheme.typography.labelLarge.tabular(),
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp, stepSize = 1.sp),
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }

        val closeInteraction = remember { MutableInteractionSource() }
        FilledTonalIconButton(
            onClick = onClose,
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
            Icon(Icons.Default.Close, contentDescription = "Close filters")
        }
    }
}

@Composable
private fun ScopeBentoSection(
    activeKindMode: SpendingKindMode,
    expenseScopeCount: Int,
    isOled: Boolean,
    reducedMotion: Boolean,
    fontScale: Float,
    onSelectKindMode: (SpendingKindMode) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Transaction Type Scope",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val useStackedAdaptive = fontScale >= 1.3f || maxWidth < 332.dp
            if (useStackedAdaptive) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    ExpensesHeroTile(
                        selected = activeKindMode == SpendingKindMode.EXPENSE,
                        expenseCount = expenseScopeCount,
                        isOled = isOled,
                        reducedMotion = reducedMotion,
                        compactHorizontal = true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onSelectKindMode(SpendingKindMode.EXPENSE) },
                    )
                    ScopePillTile(
                        label = "Income",
                        selected = activeKindMode == SpendingKindMode.INCOME,
                        selectedBg = colors.secondaryContainer,
                        selectedFg = colors.onSecondaryContainer,
                        selectedOutline = colors.secondary,
                        isOled = isOled,
                        reducedMotion = reducedMotion,
                        leadingIcon = Icons.Rounded.ArrowDownward,
                        testTag = "FilterScope_${SpendingKindMode.INCOME.name}",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onSelectKindMode(SpendingKindMode.INCOME) },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        ScopePillTile(
                            label = "Transfers",
                            selected = activeKindMode == SpendingKindMode.TRANSFER,
                            selectedBg = colors.tertiaryContainer,
                            selectedFg = colors.onTertiaryContainer,
                            selectedOutline = colors.tertiary,
                            isOled = isOled,
                            reducedMotion = reducedMotion,
                            testTag = "FilterScope_${SpendingKindMode.TRANSFER.name}",
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectKindMode(SpendingKindMode.TRANSFER) },
                        )
                        ScopePillTile(
                            label = "All Types",
                            selected = activeKindMode == SpendingKindMode.ALL,
                            selectedBg = colors.primaryContainer,
                            selectedFg = colors.onPrimaryContainer,
                            selectedOutline = colors.primary,
                            isOled = isOled,
                            reducedMotion = reducedMotion,
                            testTag = "FilterScope_${SpendingKindMode.ALL.name}",
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectKindMode(SpendingKindMode.ALL) },
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    ExpensesHeroTile(
                        selected = activeKindMode == SpendingKindMode.EXPENSE,
                        expenseCount = expenseScopeCount,
                        isOled = isOled,
                        reducedMotion = reducedMotion,
                        compactHorizontal = false,
                        modifier = Modifier
                            .weight(1.25f)
                            .fillMaxHeight(),
                        onClick = { onSelectKindMode(SpendingKindMode.EXPENSE) },
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        ScopePillTile(
                            label = "Income",
                            selected = activeKindMode == SpendingKindMode.INCOME,
                            selectedBg = colors.secondaryContainer,
                            selectedFg = colors.onSecondaryContainer,
                            selectedOutline = colors.secondary,
                            isOled = isOled,
                            reducedMotion = reducedMotion,
                            leadingIcon = Icons.Rounded.ArrowDownward,
                            testTag = "FilterScope_${SpendingKindMode.INCOME.name}",
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            onClick = { onSelectKindMode(SpendingKindMode.INCOME) },
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            ScopePillTile(
                                label = "Transfers",
                                selected = activeKindMode == SpendingKindMode.TRANSFER,
                                selectedBg = colors.tertiaryContainer,
                                selectedFg = colors.onTertiaryContainer,
                                selectedOutline = colors.tertiary,
                                isOled = isOled,
                                reducedMotion = reducedMotion,
                                testTag = "FilterScope_${SpendingKindMode.TRANSFER.name}",
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                onClick = { onSelectKindMode(SpendingKindMode.TRANSFER) },
                            )
                            ScopePillTile(
                                label = "All Types",
                                selected = activeKindMode == SpendingKindMode.ALL,
                                selectedBg = colors.primaryContainer,
                                selectedFg = colors.onPrimaryContainer,
                                selectedOutline = colors.primary,
                                isOled = isOled,
                                reducedMotion = reducedMotion,
                                testTag = "FilterScope_${SpendingKindMode.ALL.name}",
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                onClick = { onSelectKindMode(SpendingKindMode.ALL) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpensesHeroTile(
    selected: Boolean,
    expenseCount: Int,
    isOled: Boolean,
    reducedMotion: Boolean,
    compactHorizontal: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val cornerRadius by animateDpAsState(
        targetValue = if (selected) 18.dp else 26.dp,
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.78f, stiffness = 520f),
        label = "HeroTileCorner",
    )
    val shape = RoundedCornerShape(cornerRadius)
    val bgColor = if (selected) colors.primary else colors.surfaceContainerHigh
    val fgColor = if (selected) colors.onPrimary else colors.onSurface
    val subColor = if (selected) colors.onPrimary.copy(alpha = 0.85f) else colors.onSurfaceVariant
    val countLabel = if (expenseCount == 1) "1 expense" else "$expenseCount expenses"

    Surface(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = if (compactHorizontal) 64.dp else 104.dp)
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleButton)
            .clip(shape)
            .clickable(
                role = Role.RadioButton,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .semantics { this.selected = selected }
            .testTag("FilterScope_${SpendingKindMode.EXPENSE.name}"),
        shape = shape,
        color = bgColor,
        contentColor = fgColor,
        border = if (!selected && isOled) BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.35f)) else null,
    ) {
        if (compactHorizontal) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.size(34.dp),
                    shape = CircleShape,
                    color = if (selected) colors.onPrimary.copy(alpha = 0.16f) else colors.primaryContainer,
                    contentColor = if (selected) colors.onPrimary else colors.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowOutward,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Expenses",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = fgColor,
                    )
                    Text(
                        text = countLabel,
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        color = subColor,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    modifier = Modifier.size(32.dp),
                    shape = CircleShape,
                    color = if (selected) colors.onPrimary.copy(alpha = 0.16f) else colors.primaryContainer,
                    contentColor = if (selected) colors.onPrimary else colors.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowOutward,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Expenses",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = fgColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = countLabel,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = subColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScopePillTile(
    label: String,
    selected: Boolean,
    selectedBg: Color,
    selectedFg: Color,
    selectedOutline: Color,
    isOled: Boolean,
    reducedMotion: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val cornerRadius by animateDpAsState(
        targetValue = if (selected) 14.dp else 28.dp,
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.78f, stiffness = 520f),
        label = "ScopePillCorner",
    )
    val shape = RoundedCornerShape(cornerRadius)

    Surface(
        modifier = modifier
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
        color = if (selected) selectedBg else colors.surfaceContainerHigh,
        contentColor = if (selected) selectedFg else colors.onSurface,
        border = when {
            selected -> BorderStroke(1.5.dp, selectedOutline.copy(alpha = 0.75f))
            isOled -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.35f))
            else -> null
        },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 13.sp, stepSize = 1.sp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountsFilterSection(
    accounts: List<AccountEntity>,
    selectedAccountIds: Set<Long>,
    accountMatchCounts: Map<Long, Int>,
    nonCashCount: Int,
    isOled: Boolean,
    reducedMotion: Boolean,
    onToggleAccount: (Long) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Accounts & Payment Methods",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        if (accounts.isEmpty() && nonCashCount == 0 && NON_CASH_ACCOUNT_FILTER_ID !in selectedAccountIds) {
            Text(
                text = "No payment accounts available.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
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
                    AccountFilterChip(
                        name = account.name,
                        accountType = kindHint,
                        count = count,
                        selected = account.id in selectedAccountIds,
                        isOled = isOled,
                        reducedMotion = reducedMotion,
                        testTag = "FilterAccount_${account.id}",
                        onClick = { onToggleAccount(account.id) },
                    )
                }
                if (nonCashCount > 0 || NON_CASH_ACCOUNT_FILTER_ID in selectedAccountIds) {
                    AccountFilterChip(
                        name = "Non-cash",
                        accountType = "Adjustments",
                        count = nonCashCount,
                        selected = NON_CASH_ACCOUNT_FILTER_ID in selectedAccountIds,
                        isOled = isOled,
                        reducedMotion = reducedMotion,
                        testTag = "FilterAccount_NonCash",
                        onClick = { onToggleAccount(NON_CASH_ACCOUNT_FILTER_ID) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountFilterChip(
    name: String,
    accountType: String,
    count: Int,
    selected: Boolean,
    isOled: Boolean,
    reducedMotion: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val cornerRadius by animateDpAsState(
        targetValue = if (selected) 15.dp else 26.dp,
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.8f, stiffness = 520f),
        label = "AccountChipCorner",
    )
    val shape = RoundedCornerShape(cornerRadius)

    Surface(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleButton)
            .clip(shape)
            .clickable(
                role = Role.Checkbox,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .semantics {
                this.selected = selected
                contentDescription = "$name, $accountType, $count matching transactions"
            }
            .testTag(testTag),
        shape = shape,
        color = if (selected) colors.primaryContainer else colors.surfaceContainer,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
        border = when {
            selected -> BorderStroke(1.5.dp, colors.primary)
            isOled -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.42f))
            else -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.24f))
        },
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                modifier = Modifier.defaultMinSize(minWidth = 26.dp, minHeight = 26.dp),
                shape = CircleShape,
                color = if (selected) colors.primary else colors.surfaceContainerHighest,
                contentColor = if (selected) colors.onPrimary else colors.onSurfaceVariant,
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    AnimatedContent(
                        targetState = selected,
                        transitionSpec = {
                            if (reducedMotion) {
                                fadeIn(snap()) togetherWith fadeOut(snap())
                            } else {
                                (fadeIn(tween(140)) + scaleIn(initialScale = 0.7f)) togetherWith
                                    (fadeOut(tween(90)) + scaleOut(targetScale = 0.7f))
                            }
                        },
                        label = "AccountBadgeCheck",
                    ) { isChecked ->
                        if (isChecked) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                        } else {
                            Text(
                                text = count.toString(),
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = accountType,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) {
                        colors.onPrimaryContainer.copy(alpha = 0.80f)
                    } else {
                        colors.onSurfaceVariant
                    },
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AmountRangeCardSection(
    amountDraft: AmountRangeDraftState,
    hasRoundOffs: Boolean,
    includeRoundOffs: Boolean,
    isOled: Boolean,
    reducedMotion: Boolean,
    fontScale: Float,
    onSelectPreset: (SpendingAmountPreset) -> Unit,
    onSliderValueChange: (ClosedFloatingPointRange<Float>) -> Unit,
    onSliderValueChangeFinished: () -> Unit,
    onCustomTextChange: (String, String) -> Unit,
    onToggleRoundOffs: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val startInteraction = remember { MutableInteractionSource() }
    val endInteraction = remember { MutableInteractionSource() }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = colors.surfaceContainer,
        border = BorderStroke(
            width = 1.dp,
            color = colors.outlineVariant.copy(alpha = if (isOled) 0.45f else 0.28f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Amount Range",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                AmountRangeHeaderLabel(amountDraft = amountDraft)
            }

            AmountPresetChipsFlow(
                amountDraft = amountDraft,
                isOled = isOled,
                reducedMotion = reducedMotion,
                onSelectPreset = onSelectPreset,
            )

            // Thick Expressive RangeSlider
            val sliderColors = SliderDefaults.colors(
                thumbColor = colors.primary,
                activeTrackColor = colors.primary,
                inactiveTrackColor = colors.surfaceContainerHighest,
                activeTickColor = colors.onPrimary.copy(alpha = 0.40f),
                inactiveTickColor = colors.onSurfaceVariant.copy(alpha = 0.35f),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                AmountRangeSliderControl(
                    amountDraft = amountDraft,
                    sliderColors = sliderColors,
                    startInteraction = startInteraction,
                    endInteraction = endInteraction,
                    onSliderValueChange = onSliderValueChange,
                    onSliderValueChangeFinished = onSliderValueChangeFinished,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    listOf("₹0", "₹100", "₹500", "₹2K", "₹10K+").forEach { tickLabel ->
                        Text(
                            text = tickLabel,
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = colors.onSurfaceVariant.copy(alpha = 0.80f),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            AmountCustomRangeInputsSection(
                amountDraft = amountDraft,
                isOled = isOled,
                reducedMotion = reducedMotion,
                fontScale = fontScale,
                onCustomTextChange = onCustomTextChange,
            )

            if (hasRoundOffs) {
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.30f))
                FilterPresetChip(
                    label = if (includeRoundOffs) "Including round-offs" else "Excluding round-offs",
                    selected = !includeRoundOffs,
                    isOled = isOled,
                    reducedMotion = reducedMotion,
                    testTag = "FilterRoundOffToggle",
                    onClick = onToggleRoundOffs,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AmountRangeHeaderLabel(amountDraft: AmountRangeDraftState) {
    Text(
        text = formatAmountRangeChipLabel(amountDraft.draftAmountRange),
        style = MaterialTheme.typography.labelMedium.tabular(),
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AmountRangeSliderControl(
    amountDraft: AmountRangeDraftState,
    sliderColors: SliderColors,
    startInteraction: MutableInteractionSource,
    endInteraction: MutableInteractionSource,
    onSliderValueChange: (ClosedFloatingPointRange<Float>) -> Unit,
    onSliderValueChangeFinished: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    RangeSlider(
        value = amountDraft.draftSliderBounds,
        onValueChange = onSliderValueChange,
        onValueChangeFinished = onSliderValueChangeFinished,
        valueRange = 0f..1f,
        colors = sliderColors,
        startThumbInteractionSource = startInteraction,
        endThumbInteractionSource = endInteraction,
        startThumb = {
            SliderDefaults.Thumb(
                interactionSource = startInteraction,
                colors = sliderColors,
                thumbSize = DpSize(width = 7.dp, height = 30.dp),
            )
        },
        endThumb = {
            SliderDefaults.Thumb(
                interactionSource = endInteraction,
                colors = sliderColors,
                thumbSize = DpSize(width = 7.dp, height = 30.dp),
            )
        },
        track = { rangeSliderState ->
            SliderDefaults.Track(
                rangeSliderState = rangeSliderState,
                trackCornerSize = 7.dp,
                modifier = Modifier.height(14.dp),
                colors = sliderColors,
                drawStopIndicator = { offset ->
                    drawCircle(
                        color = colors.onSurfaceVariant.copy(alpha = 0.45f),
                        radius = 2.dp.toPx(),
                        center = offset,
                    )
                },
                thumbTrackGapSize = 4.dp,
                trackInsideCornerSize = 3.dp,
            )
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("FilterAmountRangeSlider")
            .semantics {
                contentDescription = "Amount range slider"
                stateDescription = formatAmountRangeChipLabel(amountDraft.draftAmountRange)
            },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AmountPresetChipsFlow(
    amountDraft: AmountRangeDraftState,
    isOled: Boolean,
    reducedMotion: Boolean,
    onSelectPreset: (SpendingAmountPreset) -> Unit,
) {
    val selectedPreset = amountDraft.selectedPreset
    val isValid = amountDraft.rangeValidation.isValid
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        SpendingAmountPreset.entries.forEach { preset ->
            val selected = selectedPreset == preset && isValid
            FilterPresetChip(
                label = preset.label,
                selected = selected,
                isOled = isOled,
                reducedMotion = reducedMotion,
                testTag = "FilterAmountPreset_${preset.name}",
                onClick = { onSelectPreset(preset) },
            )
        }
    }
}

@Composable
private fun AmountCustomRangeInputsSection(
    amountDraft: AmountRangeDraftState,
    isOled: Boolean,
    reducedMotion: Boolean,
    fontScale: Float,
    onCustomTextChange: (String, String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val minText = amountDraft.minText
    val maxText = amountDraft.maxText
    val rangeValidation = amountDraft.rangeValidation

    if (fontScale >= 1.6f) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterAmountInputField(
                value = minText,
                onValueChange = { onCustomTextChange(it, maxText) },
                label = "Minimum (₹)",
                placeholder = "0",
                isError = rangeValidation.minError != null || rangeValidation.rangeError != null,
                isOled = isOled,
                reducedMotion = reducedMotion,
                modifier = Modifier.testTag("FilterMinAmountInput"),
            )
            FilterAmountInputField(
                value = maxText,
                onValueChange = { onCustomTextChange(minText, it) },
                label = "Maximum (₹)",
                placeholder = "Any",
                isError = rangeValidation.maxError != null || rangeValidation.rangeError != null,
                isOled = isOled,
                reducedMotion = reducedMotion,
                modifier = Modifier.testTag("FilterMaxAmountInput"),
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FilterAmountInputField(
                value = minText,
                onValueChange = { onCustomTextChange(it, maxText) },
                label = "Minimum (₹)",
                placeholder = "0",
                isError = rangeValidation.minError != null || rangeValidation.rangeError != null,
                isOled = isOled,
                reducedMotion = reducedMotion,
                modifier = Modifier
                    .weight(1f)
                    .testTag("FilterMinAmountInput"),
            )
            FilterAmountInputField(
                value = maxText,
                onValueChange = { onCustomTextChange(minText, it) },
                label = "Maximum (₹)",
                placeholder = "Any",
                isError = rangeValidation.maxError != null || rangeValidation.rangeError != null,
                isOled = isOled,
                reducedMotion = reducedMotion,
                modifier = Modifier
                    .weight(1f)
                    .testTag("FilterMaxAmountInput"),
            )
        }
    }

    // Inline validation placed right below inputs so it stays visible with IME open
    AnimatedVisibility(
        visible = rangeValidation.combinedError != null,
        enter = if (reducedMotion) fadeIn(snap()) else fadeIn(tween(120)) + expandVertically(),
        exit = if (reducedMotion) fadeOut(snap()) else fadeOut(tween(90)) + shrinkVertically(),
    ) {
        rangeValidation.combinedError?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = colors.error,
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .testTag("FilterAmountValidationError"),
            )
        }
    }
}

@Composable
private fun FilterPresetChip(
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
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.8f, stiffness = 520f),
        label = "PresetChipCorner",
    )
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleButton)
            .clip(shape)
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .semantics { this.selected = selected }
            .testTag(testTag),
        shape = shape,
        color = if (selected) colors.primaryContainer else colors.surfaceContainerLow,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
        border = when {
            selected -> BorderStroke(1.5.dp, colors.primary)
            isOled -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.42f))
            else -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.28f))
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FilterAmountInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    isError: Boolean,
    isOled: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val targetBorderColor = when {
        isError -> colors.error
        focused -> colors.primary
        isOled -> colors.outlineVariant.copy(alpha = 0.45f)
        else -> colors.outlineVariant.copy(alpha = 0.35f)
    }
    val animatedBorderColor by animateColorAsState(
        targetValue = targetBorderColor,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
        label = "FilterAmountInputBorder",
    )
    val borderWidth = if (focused || isError) 1.5.dp else 1.dp
    val shape = RoundedCornerShape(16.dp)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = if (focused) colors.surfaceContainerHigh else colors.surfaceContainerLow,
        border = BorderStroke(borderWidth, animatedBorderColor),
    ) {
        TextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            isError = isError,
            label = {
                Text(
                    text = label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            placeholder = {
                Text(
                    text = placeholder,
                    color = colors.onSurfaceVariant.copy(alpha = 0.65f),
                )
            },
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold).tabular(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                errorContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
                errorIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused },
        )
    }
}
