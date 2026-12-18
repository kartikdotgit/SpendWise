package com.spendtrack.app.ui.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.SouthWest
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.RoundedPolygon
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.domain.PersonLedgerSummary
import com.spendtrack.app.domain.money
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.components.ExpressiveWavyProgressBar
import com.spendtrack.app.ui.components.SpendTrackFormBottomBar
import com.spendtrack.app.ui.components.expressiveSegmentShape
import com.spendtrack.app.ui.components.isolateHorizontalCarouselGestures
import com.spendtrack.app.ui.components.rememberIsTrueBlackOled
import com.spendtrack.app.ui.components.spendTrackTonalBorder
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.formatDdMmmYyyy
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.theme.SpendTrackThemeTokens
import kotlinx.coroutines.flow.distinctUntilChanged

internal val LedgerSheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
internal val LedgerHeroShape = RoundedCornerShape(28.dp)
internal val LedgerCardShape = RoundedCornerShape(24.dp)
internal val LedgerInputShape = RoundedCornerShape(20.dp)

internal fun formatLedgerAmount(paise: Long, amountsHidden: Boolean): String =
    if (amountsHidden) "₹••••" else money(paise)

internal fun ledgerPersonInitials(displayName: String): String {
    val parts = displayName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(1).uppercase()
        else -> "${parts.first().take(1)}${parts.last().take(1)}".uppercase()
    }
}

internal fun formatPersonLedgerStatus(
    summary: PersonLedgerSummary,
    amountsHidden: Boolean,
): String {
    if (summary.needsReview) return "Review balance"
    val statusLabel = when {
        summary.canSquareOff -> "Matched · ${formatLedgerAmount(summary.pendingOwedToMePaise, amountsHidden)} each"
        summary.netDirection == OwedDirection.OWED_TO_ME -> "Owes you"
        summary.netDirection == OwedDirection.I_OWE -> "You owe"
        else -> "Settled"
    }
    return if (!summary.canSquareOff && summary.entries.size > 1) {
        "$statusLabel · ${summary.entries.size} entries"
    } else {
        statusLabel
    }
}

internal fun resolveLedgerHeroStateDescription(
    label: String,
    isReceivable: Boolean,
    isActive: Boolean,
    amountsHidden: Boolean,
): String {
    val flowDescription = if (isReceivable) "Incoming receivable" else "Outgoing payable"
    val balanceState = when {
        amountsHidden -> "amount hidden"
        isActive -> "active balance"
        else -> "zero balance"
    }
    return "$label, $flowDescription, $balanceState"
}

internal fun resolveSnapCarouselCardWidth(viewportWidth: Dp): Dp {
    val minSafe = minOf(240.dp, (viewportWidth - 32.dp).coerceAtLeast(160.dp))
    return (viewportWidth * 0.80f).coerceAtLeast(minSafe)
}

/**
 * Prominent Material 3 Expressive two-zone balance hero for Ledger receivables and payables.
 * Renders side-by-side metric cards with static directional flow motifs and positive/payable
 * semantic tonal containers, adapting to a vertical stack on narrow screens or large font scales.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LedgerBalanceHero(
    owedToMePaise: Long?,
    iOwePaise: Long?,
    amountsHidden: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val semanticPositive = SpendTrackThemeTokens.semanticColors.positive
    val fontScale = LocalDensity.current.fontScale
    val owedToMeText = when {
        amountsHidden -> "₹••••"
        owedToMePaise == null -> "Unavailable"
        else -> money(owedToMePaise)
    }
    val iOweText = when {
        amountsHidden -> "₹••••"
        iOwePaise == null -> "Unavailable"
        else -> money(iOwePaise)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("LedgerBalanceHero"),
    ) {
        val stackVertically = fontScale >= 1.4f || maxWidth < 310.dp
        if (stackVertically) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LedgerBalanceHeroMetricCard(
                    label = "Owed to you",
                    amountText = owedToMeText,
                    isReceivable = true,
                    isActive = (owedToMePaise ?: 0L) > 0L,
                    amountsHidden = amountsHidden,
                    accentColor = semanticPositive,
                    directionIcon = Icons.Rounded.SouthWest,
                    badgePolygon = MaterialShapes.Cookie9Sided,
                    fillEqualHeight = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("LedgerOwedToYouCard"),
                )
                LedgerBalanceHeroMetricCard(
                    label = "You owe",
                    amountText = iOweText,
                    isReceivable = false,
                    isActive = (iOwePaise ?: 0L) > 0L,
                    amountsHidden = amountsHidden,
                    accentColor = colors.error,
                    directionIcon = Icons.Rounded.NorthEast,
                    badgePolygon = MaterialShapes.Clover4Leaf,
                    fillEqualHeight = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("LedgerYouOweCard"),
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LedgerBalanceHeroMetricCard(
                    label = "Owed to you",
                    amountText = owedToMeText,
                    isReceivable = true,
                    isActive = (owedToMePaise ?: 0L) > 0L,
                    amountsHidden = amountsHidden,
                    accentColor = semanticPositive,
                    directionIcon = Icons.Rounded.SouthWest,
                    badgePolygon = MaterialShapes.Cookie9Sided,
                    fillEqualHeight = true,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("LedgerOwedToYouCard"),
                )
                LedgerBalanceHeroMetricCard(
                    label = "You owe",
                    amountText = iOweText,
                    isReceivable = false,
                    isActive = (iOwePaise ?: 0L) > 0L,
                    amountsHidden = amountsHidden,
                    accentColor = colors.error,
                    directionIcon = Icons.Rounded.NorthEast,
                    badgePolygon = MaterialShapes.Clover4Leaf,
                    fillEqualHeight = true,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("LedgerYouOweCard"),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LedgerBalanceHeroMetricCard(
    label: String,
    amountText: String,
    isReceivable: Boolean,
    isActive: Boolean,
    amountsHidden: Boolean,
    accentColor: Color,
    directionIcon: ImageVector,
    badgePolygon: RoundedPolygon,
    fillEqualHeight: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val isOled = rememberIsTrueBlackOled()

    val containerColor = if (isActive) {
        accentColor.copy(alpha = if (isDark) 0.17f else 0.10f).compositeOver(colors.surfaceContainerHigh)
    } else {
        colors.surfaceContainerHigh
    }
    val badgeContainerColor = if (isActive) {
        accentColor.copy(alpha = if (isDark) 0.24f else 0.16f).compositeOver(containerColor)
    } else {
        colors.surfaceContainerHighest
    }
    val badgeContentColor = if (isActive) accentColor else colors.onSurfaceVariant
    val valueColor = if (isActive) accentColor else colors.onSurface
    val labelColor = if (isActive) colors.onSurface else colors.onSurfaceVariant
    val border = BorderStroke(
        width = 1.dp,
        color = when {
            isActive -> accentColor.copy(alpha = if (isOled) 0.48f else 0.28f)
            isOled -> colors.outlineVariant.copy(alpha = 0.45f)
            else -> colors.outlineVariant.copy(alpha = 0.22f)
        },
    )
    val motifFillColor = accentColor.copy(
        alpha = when {
            isActive && isDark -> 0.10f
            isActive -> 0.08f
            else -> 0.04f
        },
    )
    val motifStrokeColor = accentColor.copy(
        alpha = when {
            isActive && isDark -> 0.24f
            isActive -> 0.18f
            else -> 0.08f
        },
    )
    val accessibilityState = resolveLedgerHeroStateDescription(
        label = label,
        isReceivable = isReceivable,
        isActive = isActive,
        amountsHidden = amountsHidden,
    )

    Card(
        modifier = modifier.semantics(mergeDescendants = true) {
            stateDescription = accessibilityState
        },
        shape = LedgerCardShape,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = border,
    ) {
        val fillModifier = if (fillEqualHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth()
        Box(modifier = fillModifier) {
            // Static geometric directional flow motif (never implies historical time-series trends)
            Canvas(modifier = Modifier.matchParentSize()) {
                val badgeCenterX = size.width - 31.dp.toPx()
                val badgeCenterY = 31.dp.toPx()
                val motifStroke = 1.5.dp.toPx()
                drawCircle(
                    color = motifFillColor,
                    radius = 52.dp.toPx(),
                    center = Offset(badgeCenterX, badgeCenterY),
                )
                if (isReceivable) {
                    drawCircle(
                        color = motifStrokeColor,
                        radius = 31.dp.toPx(),
                        center = Offset(badgeCenterX, badgeCenterY),
                        style = Stroke(width = motifStroke),
                    )
                    drawCircle(
                        color = motifStrokeColor.copy(alpha = motifStrokeColor.alpha * 0.65f),
                        radius = 46.dp.toPx(),
                        center = Offset(badgeCenterX, badgeCenterY),
                        style = Stroke(width = motifStroke),
                    )
                } else {
                    drawArc(
                        color = motifStrokeColor,
                        startAngle = 115f,
                        sweepAngle = 135f,
                        useCenter = false,
                        topLeft = Offset(badgeCenterX - 32.dp.toPx(), badgeCenterY - 32.dp.toPx()),
                        size = Size(64.dp.toPx(), 64.dp.toPx()),
                        style = Stroke(width = motifStroke, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = motifStrokeColor.copy(alpha = motifStrokeColor.alpha * 0.65f),
                        startAngle = 115f,
                        sweepAngle = 135f,
                        useCenter = false,
                        topLeft = Offset(badgeCenterX - 47.dp.toPx(), badgeCenterY - 47.dp.toPx()),
                        size = Size(94.dp.toPx(), 94.dp.toPx()),
                        style = Stroke(width = motifStroke, cap = StrokeCap.Round),
                    )
                }
            }

            Column(
                modifier = fillModifier.padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = labelColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 6.dp),
                    )
                    ExpressiveTonalIconBadge(
                        icon = directionIcon,
                        contentDescription = null,
                        containerColor = badgeContainerColor,
                        contentColor = badgeContentColor,
                        polygon = badgePolygon,
                        size = 34.dp,
                        iconSize = 18.dp,
                    )
                }

                Text(
                    text = amountText,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 25.sp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp,
                    ).tabular(),
                    color = valueColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    autoSize = if (amountsHidden) {
                        null
                    } else {
                        TextAutoSize.StepBased(
                            minFontSize = 12.sp,
                            maxFontSize = 25.sp,
                            stepSize = 1.sp,
                        )
                    },
                )
            }
        }
    }
}

/**
 * Reusable snapping horizontal carousel section: full-width single item when one entry exists,
 * and an ~80% viewport-width snapping LazyRow with 16dp content padding, 12dp gap, visible peek,
 * stable keys, and snap-settled selection haptics for two or more items.
 */
@Composable
internal fun <T> ExpressiveSnapCarouselSection(
    items: List<T>,
    itemKey: (T) -> Any,
    modifier: Modifier = Modifier,
    carouselTestTag: String? = null,
    containerTestTag: String? = null,
    singleItemContentPadding: PaddingValues = PaddingValues(horizontal = 20.dp),
    itemContent: @Composable (item: T, itemModifier: Modifier) -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    if (items.isEmpty()) return
    if (items.size == 1) {
        val singleItem = items.first()
        Box(modifier = modifier.padding(singleItemContentPadding)) {
            itemContent(singleItem, Modifier.fillMaxWidth())
        }
        return
    }

    val carouselState = rememberLazyListState()
    val currentItems by rememberUpdatedState(items)
    val currentKeySelector by rememberUpdatedState(itemKey)
    var settledKey by remember { mutableStateOf(itemKey(items.first())) }
    var awaitingSnapHaptic by remember { mutableStateOf(false) }
    LaunchedEffect(carouselState) {
        snapshotFlow { carouselState.isScrollInProgress to carouselState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { (isScrolling, visibleIndex) ->
                if (isScrolling) {
                    awaitingSnapHaptic = true
                } else if (awaitingSnapHaptic) {
                    awaitingSnapHaptic = false
                    val candidateKey = currentItems.getOrNull(visibleIndex)?.let(currentKeySelector)
                    if (candidateKey != null && candidateKey != settledKey) {
                        settledKey = candidateKey
                        haptics.selection()
                    }
                }
            }
    }
    val snapBehavior = rememberSnapFlingBehavior(
        lazyListState = carouselState,
        snapPosition = SnapPosition.Start,
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .let { if (containerTestTag != null) it.testTag(containerTestTag) else it },
    ) {
        val cardWidth = resolveSnapCarouselCardWidth(maxWidth)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .isolateHorizontalCarouselGestures()
        ) {
            LazyRow(
                state = carouselState,
                flingBehavior = snapBehavior,
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .let { if (carouselTestTag != null) it.testTag(carouselTestTag) else it },
            ) {
                items(items, key = itemKey, contentType = { "snap_carousel_card" }) { item ->
                    itemContent(item, Modifier.width(cardWidth))
                }
            }
        }
    }
}

/**
 * Snapping horizontal carousel when two or more loans exist; full-width card for one loan.
 */
@Composable
internal fun LoanCarouselSection(
    loans: List<LoanEntity>,
    amountsHidden: Boolean,
    onShowHistory: (LoanEntity) -> Unit,
    onEditDetails: (LoanEntity) -> Unit,
    onQuickRepay: (LoanEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberSpendTrackHaptics()
    ExpressiveSnapCarouselSection(
        items = loans,
        itemKey = { "loan_${it.id}" },
        modifier = modifier,
        containerTestTag = "LoansCarouselContainer",
        carouselTestTag = "LoansCarousel",
    ) { loan, itemModifier ->
        LoanCarouselCard(
            loan = loan,
            amountsHidden = amountsHidden,
            onShowHistory = { onShowHistory(loan) },
            onEditDetails = {
                haptics.click()
                onEditDetails(loan)
            },
            onQuickRepay = {
                haptics.click()
                onQuickRepay(loan)
            },
            modifier = itemModifier.let {
                if (loans.size > 1) it.testTag("LoanCarouselCard_${loan.id}") else it
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoanCarouselCard(
    loan: LoanEntity,
    amountsHidden: Boolean,
    onShowHistory: () -> Unit,
    onEditDetails: () -> Unit,
    onQuickRepay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val cardInteraction = remember { MutableInteractionSource() }
    val repaid = if (loan.originalPrincipalPaise > 0L) {
        ((loan.originalPrincipalPaise - loan.currentOutstandingPaise).toFloat() / loan.originalPrincipalPaise)
            .coerceIn(0f, 1f)
    } else 0f
    val isSettled = loan.currentOutstandingPaise == 0L

    Card(
        modifier = modifier
            .pressScale(cardInteraction, targetScale = 0.985f)
            .clickable(interactionSource = cardInteraction, indication = null) {
                haptics.click()
                onShowHistory()
            },
        shape = LedgerHeroShape,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
        border = spendTrackTonalBorder(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = loan.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 6.dp),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = when {
                            amountsHidden -> colors.surfaceContainerHighest
                            isSettled -> colors.secondaryContainer
                            else -> colors.primaryContainer
                        },
                    ) {
                        Text(
                            text = when {
                                amountsHidden -> "••% Paid"
                                isSettled -> "Settled"
                                else -> "${(repaid * 100).toInt()}% Paid"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold).tabular(),
                            color = when {
                                amountsHidden -> colors.onSurfaceVariant
                                isSettled -> colors.onSecondaryContainer
                                else -> colors.onPrimaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    val editInteraction = remember { MutableInteractionSource() }
                    FilledTonalIconButton(
                        onClick = onEditDetails,
                        shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = colors.surfaceContainerHigh,
                            contentColor = colors.onSurfaceVariant,
                        ),
                        interactionSource = editInteraction,
                        modifier = Modifier
                            .size(48.dp)
                            .pressScale(editInteraction, targetScale = SpendTrackMotion.ScaleIcon),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit ${loan.name}",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Text(
                text = formatLedgerAmount(loan.currentOutstandingPaise, amountsHidden),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold).tabular(),
                color = colors.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                autoSize = if (amountsHidden) {
                    null
                } else {
                    TextAutoSize.StepBased(
                        minFontSize = 16.sp,
                        maxFontSize = 24.sp,
                        stepSize = 1.sp,
                    )
                },
            )

            ExpressiveWavyProgressBar(
                progress = if (amountsHidden) 0f else repaid,
                color = if (amountsHidden) colors.onSurfaceVariant.copy(alpha = 0.45f) else colors.primary,
                trackColor = colors.surfaceContainerHighest,
                modifier = Modifier.semantics {
                    if (amountsHidden) {
                        stateDescription = "Loan repayment progress hidden"
                    }
                },
            )

            val footerContent: @Composable () -> Unit = {
                Column(
                    modifier = if (fontScale >= 1.5f) Modifier.fillMaxWidth() else Modifier.weight(1f).padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "EMI ${formatLedgerAmount(loan.emiPaise, amountsHidden)}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium).tabular(),
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Due ${formatDdMmmYyyy(loan.nextDueEpochDay)}",
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!isSettled) {
                    val repayInteraction = remember { MutableInteractionSource() }
                    FilledTonalButton(
                        onClick = onQuickRepay,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        interactionSource = repayInteraction,
                        modifier = (if (fontScale >= 1.5f) Modifier.fillMaxWidth() else Modifier)
                            .defaultMinSize(minHeight = 48.dp)
                            .pressScale(repayInteraction),
                    ) {
                        Text("Repay", maxLines = 1, softWrap = false)
                    }
                } else {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceContainerHigh,
                    ) {
                        Text(
                            text = "Paid in full",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            if (fontScale >= 1.5f) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "EMI ${formatLedgerAmount(loan.emiPaise, amountsHidden)}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium).tabular(),
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Due ${formatDdMmmYyyy(loan.nextDueEpochDay)}",
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!isSettled) {
                        val repayInteraction = remember { MutableInteractionSource() }
                        FilledTonalButton(
                            onClick = onQuickRepay,
                            shapes = ButtonDefaults.shapes(),
                            interactionSource = repayInteraction,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .pressScale(repayInteraction),
                        ) {
                            Text("Repay", maxLines = 1, softWrap = false)
                        }
                    } else {
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceContainerHigh,
                        ) {
                            Text(
                                text = "Paid in full",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    footerContent()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PersonLedgerContactCard(
    summary: PersonLedgerSummary,
    statusText: String,
    amountsHidden: Boolean,
    index: Int,
    totalCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onSquareOffClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val cardInteraction = remember { MutableInteractionSource() }
    val shape = expressiveSegmentShape(index, totalCount)

    val statusColor = when {
        summary.canSquareOff -> colors.tertiary
        summary.netDirection == OwedDirection.OWED_TO_ME -> colors.primary
        summary.netDirection == OwedDirection.I_OWE -> colors.error
        else -> colors.onSurfaceVariant
    }
    val avatarContainer = when {
        summary.canSquareOff -> colors.tertiaryContainer
        summary.netDirection == OwedDirection.OWED_TO_ME -> colors.primaryContainer
        summary.netDirection == OwedDirection.I_OWE -> colors.errorContainer
        else -> colors.surfaceContainerHigh
    }
    val avatarContent = when {
        summary.canSquareOff -> colors.onTertiaryContainer
        summary.netDirection == OwedDirection.OWED_TO_ME -> colors.onPrimaryContainer
        summary.netDirection == OwedDirection.I_OWE -> colors.onErrorContainer
        else -> colors.onSurfaceVariant
    }
    val avatarPolygon = remember(summary.normalizedName) {
        if (summary.normalizedName.hashCode() % 2 == 0) {
            MaterialShapes.Cookie9Sided
        } else {
            MaterialShapes.Clover4Leaf
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .pressScale(cardInteraction, targetScale = SpendTrackMotion.ScaleRow)
            .clip(shape)
            .clickable(
                interactionSource = cardInteraction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            ),
        shape = shape,
        color = colors.surfaceContainerLow,
        border = if (rememberIsTrueBlackOled()) {
            BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.35f))
        } else null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = avatarPolygon.toShape(),
                    color = avatarContainer,
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Text(
                            text = ledgerPersonInitials(summary.displayName),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = avatarContent,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = summary.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = if (summary.canSquareOff) statusColor else colors.onSurfaceVariant,
                        maxLines = if (fontScale >= 1.5f) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onSquareOffClick != null && fontScale < 1.5f) {
                    FilledTonalButton(
                        onClick = onSquareOffClick,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Square Off", maxLines = 1, softWrap = false)
                    }
                } else if (onSquareOffClick == null) {
                    Text(
                        text = if (summary.needsReview && !amountsHidden) "Unavailable" else formatLedgerAmount(summary.netAmountPaise, amountsHidden),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold).tabular(),
                        color = statusColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "View details",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            if (onSquareOffClick != null && fontScale >= 1.5f) {
                FilledTonalButton(
                    onClick = onSquareOffClick,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Square Off", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/**
 * Shared 28dp expressive ModalBottomSheet shell with drag handle, header, circular tonal close button,
 * and proper navigation/IME inset clearance.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LedgerExpressiveModalSheet(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    closeContentDescription: String = "Close",
    dismissEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Expanded,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = { if (dismissEnabled) onDismiss() },
        sheetState = sheetState,
        shape = LedgerSheetShape,
        containerColor = colors.surfaceContainerHigh,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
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
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                val closeInteraction = remember { MutableInteractionSource() }
                FilledTonalIconButton(
                    enabled = dismissEnabled,
                    onClick = {
                        if (dismissEnabled) {
                            haptics.click()
                            onDismiss()
                        }
                    },
                    shapes = IconButtonDefaults.shapes(),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = colors.surfaceContainerHighest,
                        contentColor = colors.onSurfaceVariant,
                    ),
                    interactionSource = closeInteraction,
                    modifier = Modifier
                        .size(48.dp)
                        .pressScale(closeInteraction, targetScale = SpendTrackMotion.ScaleIcon),
                ) {
                    Icon(Icons.Default.Close, contentDescription = closeContentDescription)
                }
            }
            content()
        }
    }
}

/**
 * Responsive 2-column field wrapper that pairs fields side-by-side on standard viewports
 * and stacks vertically when viewport width is tight or accessibility font scale >= 1.5f.
 */
@Composable
internal fun LedgerResponsiveFieldPair(
    modifier: Modifier = Modifier,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val stackVertically = fontScale >= 1.3f || maxWidth < 340.dp
        if (stackVertically) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        }
    }
}

/**
 * Shared scaffold for Add Loan, Edit Loan, and Add Owed Entry screens.
 */
@Composable
internal fun LedgerFormScaffold(
    title: String,
    subtitle: String,
    saveButtonText: String,
    saveEnabled: Boolean,
    onBack: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    trailingHeaderContent: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            ExpressiveScreenHeader(
                title = title,
                subtitle = subtitle,
                subtitleMaxLines = 2,
                onBack = onBack,
                enforceMinTouchTargets = true,
                trailingContent = trailingHeaderContent,
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            )
        },
        bottomBar = {
            SpendTrackFormBottomBar(
                buttonText = saveButtonText,
                enabled = saveEnabled,
                onClick = onSave,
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
            content = content,
        )
    }
}
