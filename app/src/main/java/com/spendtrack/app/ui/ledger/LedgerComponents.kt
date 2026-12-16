package com.spendtrack.app.ui.ledger

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.domain.PersonLedgerSummary
import com.spendtrack.app.domain.money
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveWavyProgressBar
import com.spendtrack.app.ui.components.SpendTrackFormBottomBar
import com.spendtrack.app.ui.components.expressiveSegmentShape
import com.spendtrack.app.ui.components.rememberIsTrueBlackOled
import com.spendtrack.app.ui.components.spendTrackTonalBorder
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.formatDdMmmYyyy
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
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

/**
 * Compact 48–52dp pill ticker summarizing Owed to you and You owe balances.
 * Adapts smoothly to a stacked pill layout at large accessibility font scales.
 */
@Composable
internal fun LedgerBalancePillTicker(
    owedToMePaise: Long,
    iOwePaise: Long,
    amountsHidden: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val useStackedLayout = fontScale >= 1.5f
    val containerShape: Shape = if (useStackedLayout) LedgerCardShape else CircleShape
    val owedToMeText = formatLedgerAmount(owedToMePaise, amountsHidden)
    val iOweText = formatLedgerAmount(iOwePaise, amountsHidden)
    val owedToMeColor = if (owedToMePaise > 0L) colors.primary else colors.onSurface
    val iOweColor = if (iOwePaise > 0L) colors.error else colors.onSurface

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 50.dp)
            .testTag("LedgerBalancePillTicker"),
        shape = containerShape,
        color = colors.surfaceContainerLow,
        border = spendTrackTonalBorder(),
    ) {
        if (useStackedLayout) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LedgerTickerStackedRow(
                    label = "Owed to you",
                    amountText = owedToMeText,
                    amountColor = owedToMeColor,
                )
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.4f))
                LedgerTickerStackedRow(
                    label = "You owe",
                    amountText = iOweText,
                    amountColor = iOweColor,
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .defaultMinSize(minHeight = 50.dp)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LedgerTickerHalf(
                    label = "Owed to you",
                    amountText = owedToMeText,
                    amountColor = owedToMeColor,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                )
                VerticalDivider(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(vertical = 4.dp),
                    thickness = 1.dp,
                    color = colors.outlineVariant.copy(alpha = 0.45f),
                )
                LedgerTickerHalf(
                    label = "You owe",
                    amountText = iOweText,
                    amountColor = iOweColor,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun LedgerTickerHalf(
    label: String,
    amountText: String,
    amountColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = amountText,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold).tabular(),
            color = amountColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(
                minFontSize = 11.sp,
                maxFontSize = 15.sp,
                stepSize = 0.5.sp,
            ),
        )
    }
}

@Composable
private fun LedgerTickerStackedRow(
    label: String,
    amountText: String,
    amountColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
        )
        Text(
            text = amountText,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold).tabular(),
            color = amountColor,
            maxLines = 1,
            softWrap = false,
        )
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
    if (loans.size == 1) {
        val loan = loans.first()
        Box(modifier = modifier.padding(horizontal = 20.dp)) {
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
                modifier = Modifier.fillMaxWidth(),
            )
        }
        return
    }

    val carouselState = rememberLazyListState()
    val currentLoans by rememberUpdatedState(loans)
    var settledLoanId by remember { mutableStateOf(loans.firstOrNull()?.id) }
    var awaitingSnapHaptic by remember { mutableStateOf(false) }
    LaunchedEffect(carouselState) {
        snapshotFlow { carouselState.isScrollInProgress to carouselState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { (isScrolling, visibleIndex) ->
                if (isScrolling) {
                    awaitingSnapHaptic = true
                } else if (awaitingSnapHaptic) {
                    awaitingSnapHaptic = false
                    val candidateId = currentLoans.getOrNull(visibleIndex)?.id
                    if (candidateId != null && candidateId != settledLoanId) {
                        settledLoanId = candidateId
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
            .testTag("LoansCarouselContainer"),
    ) {
        val cardWidth = (maxWidth * 0.80f).coerceAtLeast(240.dp)
        LazyRow(
            state = carouselState,
            flingBehavior = snapBehavior,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("LoansCarousel"),
        ) {
            items(loans, key = { "loan_${it.id}" }) { loan ->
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
                    modifier = Modifier
                        .width(cardWidth)
                        .testTag("LoanCarouselCard_${loan.id}"),
                )
            }
        }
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
                        color = if (isSettled) colors.secondaryContainer else colors.primaryContainer,
                    ) {
                        Text(
                            text = if (isSettled) "Settled" else "${(repaid * 100).toInt()}% Paid",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold).tabular(),
                            color = if (isSettled) colors.onSecondaryContainer else colors.onPrimaryContainer,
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
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 16.sp,
                    maxFontSize = 24.sp,
                    stepSize = 1.sp,
                ),
            )

            ExpressiveWavyProgressBar(
                progress = repaid,
                color = colors.primary,
                trackColor = colors.surfaceContainerHighest,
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
    onSquareOffClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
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
                        text = formatLedgerAmount(summary.netAmountPaise, amountsHidden),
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
    content: @Composable ColumnScope.() -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Expanded,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                    onClick = {
                        haptics.click()
                        onDismiss()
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
        val stackVertically = fontScale >= 1.5f || maxWidth < 300.dp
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
