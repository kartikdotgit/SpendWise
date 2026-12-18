package com.spendtrack.app.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.components.ExpressiveWavyProgressBar
import com.spendtrack.app.ui.components.tabular

@Composable
fun TopBudgetCategoryCard(
    item: TopBudgetItem,
    modifier: Modifier = Modifier,
    amountsHidden: Boolean = false,
) {
    val isOverBudget = !amountsHidden && item.spentPaise > item.budgetPaise
    val pillContainer = when {
        amountsHidden -> MaterialTheme.colorScheme.surfaceContainerHighest
        isOverBudget -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val pillContent = when {
        amountsHidden -> MaterialTheme.colorScheme.onSurfaceVariant
        isOverBudget -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    val progressColor = when {
        amountsHidden -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        isOverBudget -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                if (amountsHidden) {
                    stateDescription = "Budget amounts hidden"
                }
            },
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.categoryName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(100),
                    color = pillContainer
                ) {
                    Text(
                        text = if (amountsHidden) "••%" else item.utilizationPercentageFormatted,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold).tabular(),
                        color = pillContent,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            ExpressiveWavyProgressBar(
                progress = if (amountsHidden) 0f else item.visualProgress,
                color = progressColor,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )
            Text(
                text = if (amountsHidden) {
                    "${com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK} / ${com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK}"
                } else {
                    "${TopBudgetsCalculator.formatCompactMoney(item.spentPaise)} / ${TopBudgetsCalculator.formatCompactMoney(item.budgetPaise)}"
                },
                style = MaterialTheme.typography.bodyMedium.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun TopBudgetCategoriesEmptyCard(
    modifier: Modifier = Modifier,
) {
    ExpressiveEmptyStateCard(
        title = "No budgets set yet",
        message = "Set category budgets in Settings to track utilization here.",
        icon = Icons.Rounded.PieChart,
        modifier = modifier
    )
}
