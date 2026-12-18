package com.spendtrack.app.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK
import com.spendtrack.app.domain.formatMaskedMoney
import com.spendtrack.app.ui.MetricTrendPill
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveSectionTitle
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.formatEpochDate
import com.spendtrack.app.domain.money

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NetWorthBreakdownScreen(
    breakdown: NetWorthBreakdown,
    onBack: () -> Unit,
    amountsHiddenOverride: Boolean? = null,
) {
    val context = LocalContext.current
    val observedHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val amountsHidden = amountsHiddenOverride ?: observedHidden
    val deltaPrefix = if (breakdown.netWorthDeltaPaise > 0L) "+" else ""
    val comparisonLabel = remember(breakdown.comparisonDate) {
        formatEpochDate(breakdown.comparisonDate.toEpochDay())
    }
    val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp + navBarsBottom),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Net Worth",
                subtitle = "Calculation breakdown",
                onBack = onBack,
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraExtraLarge,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Current Net Worth",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = formatMaskedMoney(breakdown.netWorthPaise, amountsHidden),
                            style = MaterialTheme.typography.headlineMedium.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (!amountsHidden) {
                            MetricTrendPill(breakdown.trend, onTintedContainer = true)
                        }
                    }
                    Text(
                        text = if (amountsHidden) {
                            "$HIDDEN_AMOUNT_MASK vs $comparisonLabel ($HIDDEN_AMOUNT_MASK)"
                        } else {
                            "$deltaPrefix${money(breakdown.netWorthDeltaPaise)} vs $comparisonLabel (${money(breakdown.previousNetWorthPaise)})"
                        },
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        HeroTotalsTile(
                            label = "Total Assets",
                            value = formatMaskedMoney(breakdown.totalAssetsPaise, amountsHidden),
                            modifier = Modifier.weight(1f),
                        )
                        HeroTotalsTile(
                            label = "Total Liabilities",
                            value = formatMaskedMoney(breakdown.totalLiabilitiesPaise, amountsHidden),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        item {
            ExpressiveSectionTitle(title = "How It's Calculated")
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Assets (+)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    BreakdownFormulaRow(
                        label = "Cash & Bank Accounts (${breakdown.cashAccounts.size})",
                        amountText = "+ ${formatMaskedMoney(breakdown.cashTotalPaise, amountsHidden)}",
                        amountColor = MaterialTheme.colorScheme.onSurface,
                    )
                    BreakdownFormulaRow(
                        label = "Active Fixed Deposits (${breakdown.activeFixedDeposits.size})",
                        amountText = "+ ${formatMaskedMoney(breakdown.activeFdPrincipalPaise, amountsHidden)}",
                        amountColor = MaterialTheme.colorScheme.onSurface,
                    )
                    BreakdownFormulaRow(
                        label = "Owed to You (${breakdown.owedToMePeople.size})",
                        amountText = "+ ${formatMaskedMoney(breakdown.owedToMeTotalPaise, amountsHidden)}",
                        amountColor = MaterialTheme.colorScheme.onSurface,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    BreakdownFormulaRow(
                        label = "Total Assets",
                        amountText = formatMaskedMoney(breakdown.totalAssetsPaise, amountsHidden),
                        amountColor = MaterialTheme.colorScheme.primary,
                        emphasize = true,
                    )

                    Spacer(Modifier.height(4.dp))

                    Text(
                        text = "Liabilities (−)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                    BreakdownFormulaRow(
                        label = "Credit Card Dues (${breakdown.creditCards.size})",
                        amountText = "− ${formatMaskedMoney(breakdown.creditCardDuesPaise, amountsHidden)}",
                        amountColor = MaterialTheme.colorScheme.onSurface,
                    )
                    BreakdownFormulaRow(
                        label = "Loans Included (${breakdown.includedLoans.size})",
                        amountText = "− ${formatMaskedMoney(breakdown.loansOutstandingPaise, amountsHidden)}",
                        amountColor = MaterialTheme.colorScheme.onSurface,
                    )
                    BreakdownFormulaRow(
                        label = "You Owe (${breakdown.iOwePeople.size})",
                        amountText = "− ${formatMaskedMoney(breakdown.iOweTotalPaise, amountsHidden)}",
                        amountColor = MaterialTheme.colorScheme.onSurface,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    BreakdownFormulaRow(
                        label = "Total Liabilities",
                        amountText = formatMaskedMoney(breakdown.totalLiabilitiesPaise, amountsHidden),
                        amountColor = MaterialTheme.colorScheme.error,
                        emphasize = true,
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                    BreakdownFormulaRow(
                        label = "Net Worth (Assets − Liabilities)",
                        amountText = formatMaskedMoney(breakdown.netWorthPaise, amountsHidden),
                        amountColor = if (breakdown.netWorthPaise >= 0L) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        emphasize = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroTotalsTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.09f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.tabular(),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BreakdownFormulaRow(
    label: String,
    amountText: String,
    amountColor: Color,
    emphasize: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = if (emphasize) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            fontWeight = if (emphasize) FontWeight.SemiBold else FontWeight.Normal,
            color = if (emphasize) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        )
        Text(
            text = amountText,
            style = (if (emphasize) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium).tabular(),
            fontWeight = if (emphasize) FontWeight.Bold else FontWeight.SemiBold,
            color = amountColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}
