package com.spendtrack.app.ui.spending

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WorkOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.SharedExpenseHelper
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.SettlementDeleteMode
import com.spendtrack.app.data.repository.SettlementDeletePolicy
import com.spendtrack.app.domain.money
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.charts.expressiveCategoryPalette
import com.spendtrack.app.ui.charts.resolveCategoryColor
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.components.ProvideSkeletonShimmer
import com.spendtrack.app.ui.components.SkeletonPlaceholder
import com.spendtrack.app.ui.components.SkeletonTextLine
import com.spendtrack.app.ui.components.rememberIsTrueBlackOled
import com.spendtrack.app.ui.components.spendTrackTonalBorder
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.formatFullEpochDate
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.theme.SpendTrackThemeTokens
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

private val VALID_SPENDING_EPOCH_DAYS = LocalDate.MIN.toEpochDay()..LocalDate.MAX.toEpochDay()
private val ViewerSheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

internal enum class ConnectedCardPosition {
    SINGLE,
    FIRST,
    MIDDLE,
    LAST,
}

internal fun connectedCardPosition(index: Int, size: Int): ConnectedCardPosition = when {
    size <= 1 -> ConnectedCardPosition.SINGLE
    index <= 0 -> ConnectedCardPosition.FIRST
    index >= size - 1 -> ConnectedCardPosition.LAST
    else -> ConnectedCardPosition.MIDDLE
}

internal fun connectedCardShape(position: ConnectedCardPosition): RoundedCornerShape = when (position) {
    ConnectedCardPosition.SINGLE -> RoundedCornerShape(22.dp)
    ConnectedCardPosition.FIRST -> RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
    ConnectedCardPosition.MIDDLE -> RoundedCornerShape(6.dp)
    ConnectedCardPosition.LAST -> RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 22.dp, bottomEnd = 22.dp)
}

internal fun formatSpendingDateHeading(
    epochDay: Long,
    today: LocalDate = LocalDate.now(),
    locale: Locale = Locale.getDefault(),
): String {
    if (epochDay !in VALID_SPENDING_EPOCH_DAYS) return "—"
    val todayEpoch = today.toEpochDay()
    return when (epochDay) {
        todayEpoch -> "Today"
        todayEpoch - 1L -> "Yesterday"
        else -> {
            val d = LocalDate.ofEpochDay(epochDay)
            "${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, locale)} ${d.year}"
        }
    }
}

internal fun formatTransactionRowAmount(
    amountPaise: Long,
    type: TransactionType,
    amountsHidden: Boolean,
): String {
    val absAmount = abs(amountPaise)
    return when (type) {
        TransactionType.TRANSFER -> if (amountsHidden) "₹••••" else money(absAmount)
        TransactionType.INCOME -> if (amountsHidden) "+₹••••" else "+${money(absAmount)}"
        TransactionType.EXPENSE -> if (amountsHidden) "−₹••••" else "−${money(absAmount)}"
    }
}

internal fun formatSummaryTotalText(
    netPaise: Long,
    transferPaise: Long,
    isTransferOnly: Boolean,
    amountsHidden: Boolean,
): String = when {
    isTransferOnly -> if (amountsHidden) "₹•••• transferred" else "${money(abs(transferPaise))} transferred"
    netPaise < 0L -> if (amountsHidden) "−₹••••" else "−${money(abs(netPaise))}"
    netPaise > 0L -> if (amountsHidden) "+₹••••" else "+${money(netPaise)}"
    else -> if (amountsHidden) "₹••••" else money(0L)
}

internal enum class SpendingCategoryVisualKey {
    TRANSFER,
    ROUNDOFF,
    LOAN,
    FOOD_DINING,
    GROCERIES,
    BILLS_UTILITIES,
    TRANSPORT,
    RENT_HOUSING,
    SHOPPING,
    INVESTMENT,
    HEALTH,
    ENTERTAINMENT,
    EDUCATION,
    SALARY,
    INTEREST_SAVINGS,
    CASHBACK_GIFT,
    REFUND_RETURN,
    INCOME_GENERIC,
    EXPENSE_GENERIC;

    fun toIcon(): ImageVector = when (this) {
        TRANSFER -> Icons.Rounded.SwapHoriz
        ROUNDOFF -> Icons.Rounded.AutoFixHigh
        LOAN -> Icons.Rounded.AccountBalance
        FOOD_DINING -> Icons.Rounded.Restaurant
        GROCERIES -> Icons.Rounded.ShoppingCart
        BILLS_UTILITIES -> Icons.AutoMirrored.Rounded.ReceiptLong
        TRANSPORT -> Icons.Rounded.DirectionsCar
        RENT_HOUSING -> Icons.Rounded.Home
        SHOPPING -> Icons.Rounded.ShoppingBag
        INVESTMENT -> Icons.AutoMirrored.Rounded.TrendingUp
        HEALTH -> Icons.Rounded.LocalHospital
        ENTERTAINMENT -> Icons.Rounded.Movie
        EDUCATION -> Icons.Rounded.School
        SALARY -> Icons.Rounded.WorkOutline
        INTEREST_SAVINGS -> Icons.Rounded.Savings
        CASHBACK_GIFT -> Icons.Rounded.CardGiftcard
        REFUND_RETURN -> Icons.Rounded.Replay
        INCOME_GENERIC -> Icons.Rounded.ArrowDownward
        EXPENSE_GENERIC -> Icons.Rounded.Receipt
    }
}

internal fun resolveCategoryVisualKey(
    category: CategoryEntity?,
    tx: TransactionEntity,
): SpendingCategoryVisualKey {
    if (tx.type == TransactionType.TRANSFER) return SpendingCategoryVisualKey.TRANSFER
    if (tx.isSettlementRoundoff) return SpendingCategoryVisualKey.ROUNDOFF
    if (tx.isLoanRepayment) return SpendingCategoryVisualKey.LOAN
    return resolveCategoryVisualKey(
        category = category,
        isIncomeFallback = tx.type == TransactionType.INCOME,
    )
}

internal fun resolveCategoryVisualKey(
    category: CategoryEntity?,
    isIncomeFallback: Boolean = category?.isIncomeCategory == true,
): SpendingCategoryVisualKey {
    val label = listOfNotNull(category?.iconName, category?.externalKey, category?.name)
        .joinToString(" ")
        .lowercase(Locale.ROOT)
    return when {
        category?.isSystemCategory == true || "round-off" in label || "roundoff" in label ->
            SpendingCategoryVisualKey.ROUNDOFF
        "food" in label || "dining" in label || "restaurant" in label || "cafe" in label ->
            SpendingCategoryVisualKey.FOOD_DINING
        "grocer" in label || "supermarket" in label ->
            SpendingCategoryVisualKey.GROCERIES
        "bill" in label || "utilit" in label || "electric" in label || "water" in label || "internet" in label ->
            SpendingCategoryVisualKey.BILLS_UTILITIES
        "transport" in label || "travel" in label || "metro" in label || "fuel" in label || "cab" in label ->
            SpendingCategoryVisualKey.TRANSPORT
        "rent" in label || "hous" in label || "home" in label ->
            SpendingCategoryVisualKey.RENT_HOUSING
        "shop" in label ->
            SpendingCategoryVisualKey.SHOPPING
        "invest" in label || "mutual" in label || "sip" in label ->
            SpendingCategoryVisualKey.INVESTMENT
        "loan" in label || "repayment" in label || "emi" in label ->
            SpendingCategoryVisualKey.LOAN
        "health" in label || "medic" in label || "hospital" in label ->
            SpendingCategoryVisualKey.HEALTH
        "entertain" in label || "movie" in label ->
            SpendingCategoryVisualKey.ENTERTAINMENT
        "educat" in label || "tuition" in label ->
            SpendingCategoryVisualKey.EDUCATION
        "salary" in label || "payroll" in label ->
            SpendingCategoryVisualKey.SALARY
        "interest" in label || "dividend" in label || "savings" in label ->
            SpendingCategoryVisualKey.INTEREST_SAVINGS
        "cashback" in label || "reward" in label || "gift" in label ->
            SpendingCategoryVisualKey.CASHBACK_GIFT
        "refund" in label || "return" in label || "redemption" in label ->
            SpendingCategoryVisualKey.REFUND_RETURN
        "transfer" in label ->
            SpendingCategoryVisualKey.TRANSFER
        isIncomeFallback ->
            SpendingCategoryVisualKey.INCOME_GENERIC
        else ->
            SpendingCategoryVisualKey.EXPENSE_GENERIC
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpendingSummaryRow(
    count: Int,
    netPaise: Long,
    transferPaise: Long,
    isTransferOnly: Boolean,
    hasExcludedTransactions: Boolean,
    amountsHidden: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val semanticPositive = SpendTrackThemeTokens.semanticColors.positive
    val amountText = formatSummaryTotalText(netPaise, transferPaise, isTransferOnly, amountsHidden)
    val amountColor = when {
        isTransferOnly -> colors.secondary
        netPaise > 0L -> semanticPositive
        netPaise < 0L -> colors.onSurface
        else -> colors.onSurfaceVariant
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 2.dp)
            .testTag("SpendingSummaryRow"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val labelAndCount: @Composable (Modifier) -> Unit = { rowModifier ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = rowModifier,
            ) {
                Text(
                    text = "Transactions",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceContainerHigh,
                    border = spendTrackTonalBorder(),
                ) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
        val summaryAmount: @Composable () -> Unit = {
            Text(
                text = amountText,
                style = MaterialTheme.typography.titleMedium.tabular(),
                fontWeight = FontWeight.Bold,
                color = amountColor,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag("SpendingSummaryAmount"),
            )
        }
        if (fontScale >= 1.5f) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                labelAndCount(Modifier)
                summaryAmount()
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                labelAndCount(Modifier.weight(1f, fill = false))
                summaryAmount()
            }
        }
        if (hasExcludedTransactions && !isTransferOnly) {
            Text(
                text = "Excluded entries remain listed but are omitted from totals",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun SpendingLoadingSkeleton(modifier: Modifier = Modifier) {
    ProvideSkeletonShimmer {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .testTag("SpendingLoadingSkeleton"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkeletonTextLine(textStyle = MaterialTheme.typography.titleMedium, width = 132.dp)
                SkeletonTextLine(textStyle = MaterialTheme.typography.titleMedium, width = 76.dp)
            }
            repeat(3) { idx ->
                val shape = connectedCardShape(connectedCardPosition(idx, 3))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = shape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = spendTrackTonalBorder(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SkeletonPlaceholder(
                            modifier = Modifier.size(42.dp),
                            shape = CircleShape,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SkeletonTextLine(textStyle = MaterialTheme.typography.titleSmall, widthFraction = 0.65f)
                            SkeletonTextLine(textStyle = MaterialTheme.typography.bodySmall, widthFraction = 0.45f)
                        }
                        SkeletonTextLine(textStyle = MaterialTheme.typography.titleSmall, width = 64.dp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpendingDateGroupHeader(
    group: SpendingDateGroup,
    today: LocalDate,
    amountsHidden: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val semanticPositive = SpendTrackThemeTokens.semanticColors.positive
    val dateTitle = remember(group.epochDay, today) {
        formatSpendingDateHeading(group.epochDay, today)
    }
    val subtotalText = formatSummaryTotalText(
        netPaise = group.netAmountPaise,
        transferPaise = group.transferAmountPaise,
        isTransferOnly = group.isTransferOnly,
        amountsHidden = amountsHidden,
    )
    val subtotalColor = when {
        group.isTransferOnly -> colors.secondary
        group.netAmountPaise > 0L -> semanticPositive
        group.netAmountPaise < 0L -> colors.onSurfaceVariant
        else -> colors.onSurfaceVariant
    }

    val headerModifier = modifier
        .fillMaxWidth()
        .padding(horizontal = 4.dp, vertical = 2.dp)
        .testTag("SpendingDateHeader_${group.epochDay}")
    if (fontScale >= 1.5f) {
        FlowRow(
            modifier = headerModifier,
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = dateTitle,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurfaceVariant,
            )
            Text(
                text = subtotalText,
                style = MaterialTheme.typography.labelLarge.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = subtotalColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    } else {
        Row(
            modifier = headerModifier,
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = dateTitle,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(
                text = subtotalText,
                style = MaterialTheme.typography.labelLarge.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = subtotalColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun ConnectedTransactionCard(
    transaction: TransactionEntity,
    position: ConnectedCardPosition,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    accountMap: Map<Long, AccountEntity>,
    categoryMap: Map<Long, CategoryEntity>,
    categoryColorOverride: Color?,
    linkedSettlementPersonName: String?,
    amountsHidden: Boolean,
    isHighlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val isOled = rememberIsTrueBlackOled()
    val fontScale = LocalDensity.current.fontScale
    val shape = connectedCardShape(position)
    val isTransfer = transaction.type == TransactionType.TRANSFER
    val isIncome = transaction.type == TransactionType.INCOME
    val category = categoryMap[transaction.categoryId] ?: categories.find { it.id == transaction.categoryId }
    val semanticPositive = SpendTrackThemeTokens.semanticColors.positive

    val badgePolygon = when {
        isTransfer -> MaterialShapes.Circle
        isIncome -> MaterialShapes.Cookie9Sided
        else -> MaterialShapes.Clover4Leaf
    }
    val resolvedAccent = categoryColorOverride ?: when {
        isTransfer -> colors.secondary
        isIncome -> semanticPositive
        else -> colors.primary
    }
    val badgeBg = when {
        isTransfer -> colors.secondaryContainer
        else -> resolvedAccent.copy(alpha = if (isDark) 0.16f else 0.12f)
    }
    val badgeFg = when {
        isTransfer -> colors.onSecondaryContainer
        else -> resolvedAccent
    }
    val iconVector = remember(category, transaction.type, transaction.isSettlementRoundoff, transaction.isLoanRepayment) {
        resolveCategoryVisualKey(category, transaction).toIcon()
    }

    val cardContainer by animateColorAsState(
        targetValue = if (isHighlighted) {
            colors.primaryContainer.copy(alpha = 0.35f)
        } else {
            colors.surfaceContainerLow
        },
        animationSpec = tween(SpendTrackMotion.DurationNormal, easing = SpendTrackMotion.EaseOut),
        label = "ConnectedTxHighlight",
    )
    val border = when {
        isHighlighted -> BorderStroke(2.dp, colors.primary)
        isOled -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.30f))
        else -> null
    }
    val interactionSource = remember { MutableInteractionSource() }

    val primaryTitle = when {
        isTransfer && transaction.description.isNotBlank() -> transaction.description
        isTransfer -> "Transfer"
        transaction.description.isNotBlank() -> transaction.description
        else -> category?.name ?: "Transaction"
    }
    val categoryName = category?.name ?: "Other"
    val metadataLine = if (isTransfer) {
        val src = accountMap[transaction.accountId]?.name
            ?: accounts.find { it.id == transaction.accountId }?.name ?: "Account"
        val dst = transaction.destinationAccountId?.let { dstId ->
            accountMap[dstId]?.name ?: accounts.find { it.id == dstId }?.name
        } ?: "Account"
        "$src → $dst"
    } else {
        val accName = if (transaction.isSettlementRoundoff || !transaction.affectsWalletBalance || transaction.accountId <= 0L) {
            "Non-cash"
        } else {
            accountMap[transaction.accountId]?.name
                ?: accounts.find { it.id == transaction.accountId }?.name ?: "Account"
        }
        "$categoryName · $accName"
    }

    val amountText = formatTransactionRowAmount(transaction.amountPaise, transaction.type, amountsHidden)
    val amountColor = when {
        isTransfer -> colors.secondary
        isIncome && transaction.recordAsIncome -> semanticPositive
        isIncome -> colors.onSurfaceVariant
        else -> colors.onSurface
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleRow)
            .clip(shape)
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptics.selection()
                    onClick()
                },
            )
            .testTag("SpendingTxCard_${transaction.id}"),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = cardContainer),
        border = border,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveTonalIconBadge(
                icon = iconVector,
                contentDescription = null,
                containerColor = badgeBg,
                contentColor = badgeFg,
                polygon = badgePolygon,
                size = 42.dp,
                iconSize = 19.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = primaryTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = if (fontScale >= 1.5f || transaction.isSettlementRoundoff) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(end = 10.dp),
                    )
                    Text(
                        text = amountText,
                        style = MaterialTheme.typography.titleMedium.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = amountColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Text(
                    text = metadataLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = if (fontScale >= 1.5f) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )

                val hasIndicators = transaction.isShared ||
                    !linkedSettlementPersonName.isNullOrBlank() ||
                    transaction.isExcludedFromCalculations ||
                    transaction.isSettlementRoundoff ||
                    (isIncome && !transaction.recordAsIncome) ||
                    transaction.isStatementVerified
                if (hasIndicators) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        if (transaction.isShared) {
                            val shareText = transaction.mySharePaise?.let { myShare ->
                                if (amountsHidden) "My share hidden" else "My share ${money(myShare)}"
                            }
                            val sharedWithLabel = transaction.sharedWith.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                            TxIndicatorPill(
                                label = buildString {
                                    append(shareText ?: "Shared")
                                    append(sharedWithLabel)
                                },
                                containerColor = colors.secondaryContainer,
                                contentColor = colors.onSecondaryContainer,
                            )
                        }
                        if (!linkedSettlementPersonName.isNullOrBlank()) {
                            TxIndicatorPill(
                                label = "Settlement · $linkedSettlementPersonName",
                                containerColor = colors.primaryContainer,
                                contentColor = colors.onPrimaryContainer,
                            )
                        }
                        if (transaction.isSettlementRoundoff) {
                            TxIndicatorPill(
                                label = "Round-off",
                                containerColor = colors.tertiaryContainer,
                                contentColor = colors.onTertiaryContainer,
                            )
                        }
                        if (transaction.isExcludedFromCalculations) {
                            TxIndicatorPill(
                                label = "Excluded",
                                containerColor = colors.surfaceContainerHighest,
                                contentColor = colors.onSurfaceVariant,
                            )
                        }
                        if (isIncome && !transaction.recordAsIncome) {
                            TxIndicatorPill(
                                label = "Non-income",
                                containerColor = colors.surfaceContainerHighest,
                                contentColor = colors.onSurfaceVariant,
                            )
                        }
                        if (transaction.isStatementVerified) {
                            TxIndicatorPill(
                                label = "Verified",
                                containerColor = semanticPositive.copy(alpha = 0.16f),
                                contentColor = semanticPositive,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TxIndicatorPill(
    label: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun TransactionViewerBottomSheet(
    transaction: TransactionEntity,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    linkedSettlementPersonName: String?,
    amountsHidden: Boolean,
    onEdit: (TransactionEntity) -> Unit,
    onRequestDelete: (TransactionEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val semanticPositive = SpendTrackThemeTokens.semanticColors.positive
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Expanded,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    val isTransfer = transaction.type == TransactionType.TRANSFER
    val isIncome = transaction.type == TransactionType.INCOME
    val category = categories.firstOrNull { it.id == transaction.categoryId }
    val sourceAccount = accounts.firstOrNull { it.id == transaction.accountId }
    val destAccount = transaction.destinationAccountId?.let { dst -> accounts.firstOrNull { it.id == dst } }
    val palette = expressiveCategoryPalette(isDark)
    val accentColor = when {
        isTransfer -> colors.secondary
        category != null -> resolveCategoryColor(0, category.colorHex, palette)
        isIncome -> semanticPositive
        else -> colors.primary
    }
    val badgePolygon = when {
        isTransfer -> MaterialShapes.Circle
        isIncome -> MaterialShapes.Cookie9Sided
        else -> MaterialShapes.Clover4Leaf
    }
    val iconVector = resolveCategoryVisualKey(category, transaction).toIcon()

    val titleText = when {
        transaction.description.isNotBlank() -> transaction.description
        isTransfer -> "Transfer"
        else -> category?.name ?: "Transaction"
    }
    val amountText = formatTransactionRowAmount(transaction.amountPaise, transaction.type, amountsHidden)
    val amountColor = when {
        isTransfer -> colors.secondary
        isIncome && transaction.recordAsIncome -> semanticPositive
        isIncome -> colors.onSurfaceVariant
        else -> colors.onSurface
    }
    val parsedSplit = remember(transaction.splitDetails) {
        SharedExpenseHelper.deserialize(transaction.splitDetails)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = ViewerSheetShape,
        containerColor = colors.surfaceContainerHigh,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp)
                .testTag("TransactionViewerSheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ExpressiveTonalIconBadge(
                    icon = iconVector,
                    contentDescription = null,
                    containerColor = accentColor.copy(alpha = if (isDark) 0.18f else 0.14f),
                    contentColor = accentColor,
                    polygon = badgePolygon,
                    size = 48.dp,
                    iconSize = 22.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = formatFullEpochDate(transaction.dateEpochDay),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = { haptics.click(); onDismiss() },
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close details")
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = colors.surfaceContainer,
                    border = spendTrackTonalBorder(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Amount",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                            )
                            Text(
                                text = amountText,
                                style = MaterialTheme.typography.headlineSmall.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = amountColor,
                            )
                            if (transaction.isShared && transaction.mySharePaise != null) {
                                val myShareStr = if (amountsHidden) "₹••••" else money(transaction.mySharePaise)
                                Text(
                                    text = "Your share: $myShareStr",
                                    style = MaterialTheme.typography.labelMedium.tabular(),
                                    color = colors.primary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.35f))

                        val typeDisplay = when (transaction.type) {
                            TransactionType.EXPENSE -> "Expense"
                            TransactionType.TRANSFER -> "Transfer"
                            TransactionType.INCOME -> if (transaction.recordAsIncome) {
                                "Income"
                            } else {
                                "Income (Excluded from P&L income)"
                            }
                        }
                        ViewerDetailRow(label = "Type", value = typeDisplay)

                        if (!isTransfer) {
                            ViewerDetailRow(
                                label = "Category",
                                value = category?.name ?: "Uncategorized",
                                leadingDotColor = accentColor,
                            )
                            val accDisplay = if (transaction.isSettlementRoundoff || !transaction.affectsWalletBalance || transaction.accountId <= 0L) {
                                "Non-cash adjustment"
                            } else if (sourceAccount != null) {
                                val suffix = sourceAccount.maskedNumber.takeIf { it.isNotBlank() }?.let { " · ••$it" }.orEmpty()
                                "${sourceAccount.name}$suffix"
                            } else {
                                "Account"
                            }
                            ViewerDetailRow(
                                label = if (sourceAccount?.isCreditCard == true) "Card" else "Account",
                                value = accDisplay,
                            )
                        } else {
                            ViewerDetailRow(
                                label = "From",
                                value = sourceAccount?.let {
                                    val suffix = it.maskedNumber.takeIf { m -> m.isNotBlank() }?.let { m -> " · ••$m" }.orEmpty()
                                    "${it.name}$suffix"
                                } ?: "Source Account",
                            )
                            ViewerDetailRow(
                                label = "To",
                                value = destAccount?.let {
                                    val suffix = it.maskedNumber.takeIf { m -> m.isNotBlank() }?.let { m -> " · ••$m" }.orEmpty()
                                    "${it.name}$suffix"
                                } ?: "Destination Account",
                            )
                        }

                        if (!linkedSettlementPersonName.isNullOrBlank()) {
                            ViewerDetailRow(label = "Linked Settlement", value = linkedSettlementPersonName)
                        }
                        if (transaction.originalPendingPaise != null || transaction.actualSettledPaise != null) {
                            val pendingText = transaction.originalPendingPaise?.let {
                                if (amountsHidden) "₹••••" else money(it)
                            }
                            val settledText = transaction.actualSettledPaise?.let {
                                if (amountsHidden) "₹••••" else money(it)
                            }
                            val combined = listOfNotNull(
                                pendingText?.let { "Pending $it" },
                                settledText?.let { "Settled $it" },
                            ).joinToString(" · ")
                            if (combined.isNotEmpty()) {
                                ViewerDetailRow(label = "Settlement Amounts", value = combined)
                            }
                        }
                        if (transaction.sharedWith.isNotBlank()) {
                            ViewerDetailRow(label = "Shared With", value = transaction.sharedWith)
                        }
                        if (parsedSplit != null) {
                            val sharesSummary = parsedSplit.shares.entries.joinToString(", ") { (name, paise) ->
                                val amt = if (amountsHidden) "₹••••" else money(paise)
                                "$name ($amt)"
                            }
                            ViewerDetailRow(
                                label = "${parsedSplit.splitMethod.displayName} (Paid by ${parsedSplit.payer})",
                                value = sharesSummary.ifBlank { parsedSplit.participants.joinToString(", ") },
                            )
                        }

                        val flags = buildList {
                            if (transaction.isExcludedFromCalculations) add("Excluded from calculations")
                            if (transaction.isSettlementRoundoff) add("Settlement round-off")
                            if (transaction.isLoanRepayment) add("Loan repayment")
                            if (transaction.isStatementVerified) add("Statement verified")
                            if (transaction.keepInAccountBalance) add("Kept in account balance")
                        }
                        if (flags.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                flags.forEach { flag ->
                                    TxIndicatorPill(
                                        label = flag,
                                        containerColor = colors.surfaceContainerHigh,
                                        contentColor = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        haptics.click()
                        onEdit(transaction)
                    },
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("ViewerEditButton"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Edit", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = {
                        haptics.reject()
                        onRequestDelete(transaction)
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.errorContainer,
                        contentColor = colors.onErrorContainer,
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("ViewerDeleteButton"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Delete", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun ViewerDetailRow(
    label: String,
    value: String,
    leadingDotColor: Color? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            if (leadingDotColor != null) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(leadingDotColor),
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium.tabular(),
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TransactionDeleteConfirmationDialog(
    transaction: TransactionEntity,
    linkedPersonName: String?,
    deletePolicy: SettlementDeletePolicy,
    amountsHidden: Boolean,
    onConfirm: (txId: Long, deleteGroup: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    var deleteSubmitted by remember(transaction.id) { mutableStateOf(false) }

    val pairedSibling = deletePolicy.pairedSibling
    val hasPairedGroup = pairedSibling != null
    val allowSingleDelete = deletePolicy.mode == SettlementDeleteMode.PAIR_ALLOW_BOTH_OR_SELECTED
    val targetPerson = linkedPersonName ?: "this person"
    val txLabel = transaction.description.ifBlank {
        if (transaction.type == TransactionType.TRANSFER) "Transfer" else "Transaction"
    }
    val txAmountText = if (amountsHidden) "₹••••" else money(transaction.amountPaise)

    val dialogTitle = when (deletePolicy.mode) {
        SettlementDeleteMode.PAIR_ATOMIC_ONLY -> "Delete Overpayment Settlement Pair?"
        SettlementDeleteMode.PAIR_ALLOW_BOTH_OR_SELECTED -> "Delete Settlement & Round-off?"
        SettlementDeleteMode.LINKED_SINGLE -> if (transaction.isSettlementRoundoff) {
            "Delete Round-off Entry?"
        } else {
            "Delete Linked Transaction?"
        }
        SettlementDeleteMode.STANDARD -> "Delete Transaction?"
    }

    val dialogBody = when (deletePolicy.mode) {
        SettlementDeleteMode.PAIR_ATOMIC_ONLY -> {
            val siblingDesc = pairedSibling?.description?.ifBlank { "Paired entry" } ?: "Paired entry"
            val siblingAmount = if (amountsHidden) "₹••••" else money(pairedSibling?.amountPaise ?: 0L)
            val originalNote = transaction.originalPendingPaise?.let { pending ->
                val pAmt = if (amountsHidden) "₹••••" else money(pending)
                " Restores original $pAmt pending balance for $targetPerson."
            }.orEmpty()
            "This overpayment settlement and its round-off entry are locked together so cash never becomes untracked in P&L:\n• Selected: $txLabel ($txAmountText)\n• Linked: $siblingDesc ($siblingAmount)\n\nDeleting will atomically remove both entries and restore the ledger.$originalNote"
        }
        SettlementDeleteMode.PAIR_ALLOW_BOTH_OR_SELECTED -> {
            val siblingDesc = pairedSibling?.description?.ifBlank { "Paired entry" } ?: "Paired entry"
            val siblingAmount = if (amountsHidden) "₹••••" else money(pairedSibling?.amountPaise ?: 0L)
            val originalNote = transaction.originalPendingPaise?.let { pending ->
                val pAmt = if (amountsHidden) "₹••••" else money(pending)
                " Restores original $pAmt pending balance for $targetPerson."
            }.orEmpty()
            "This entry is paired via settlement round-off:\n• Selected: $txLabel ($txAmountText)\n• Linked: $siblingDesc ($siblingAmount)\n\nDelete both linked entries together (recommended to avoid orphaned round-offs), or delete only the selected entry?$originalNote"
        }
        SettlementDeleteMode.LINKED_SINGLE -> if (transaction.isSettlementRoundoff) {
            "Deleting \"$txLabel\" ($txAmountText) will undo the write-off and restore $targetPerson's pending balance. No wallet balance will change."
        } else {
            "Deleting \"$txLabel\" ($txAmountText) will also remove its linked Personal Ledger settlement for $targetPerson and restore their owed balance."
        }
        SettlementDeleteMode.STANDARD -> {
            "Permanently delete \"$txLabel\" ($txAmountText)? Your account balance and Category Breakdown will update automatically."
        }
    }

    AlertDialog(
        onDismissRequest = { if (!deleteSubmitted) onDismiss() },
        shape = com.spendtrack.app.ui.components.ExpressiveDialogShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
        },
        title = {
            Text(
                text = dialogTitle,
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Text(
                text = dialogBody,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!deleteSubmitted) {
                        deleteSubmitted = true
                        haptics.reject()
                        onConfirm(transaction.id, hasPairedGroup)
                    }
                },
                enabled = !deleteSubmitted,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("ConfirmDeleteButton"),
            ) {
                Text(
                    text = when {
                        hasPairedGroup -> "Delete Both"
                        deletePolicy.mode == SettlementDeleteMode.LINKED_SINGLE -> "Delete & Restore"
                        else -> "Delete"
                    },
                )
            }
        },
        dismissButton = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (allowSingleDelete) {
                    TextButton(
                        onClick = {
                            if (!deleteSubmitted) {
                                deleteSubmitted = true
                                haptics.reject()
                                onConfirm(transaction.id, false)
                            }
                        },
                        enabled = !deleteSubmitted,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Only Selected")
                    }
                }
                TextButton(
                    onClick = {
                        if (!deleteSubmitted) {
                            haptics.click()
                            onDismiss()
                        }
                    },
                    enabled = !deleteSubmitted,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("CancelDeleteButton"),
                ) {
                    Text("Cancel")
                }
            }
        },
    )
}
