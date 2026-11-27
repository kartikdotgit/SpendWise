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
) {
    val isOverBudget = item.spentPaise > item.budgetPaise
    val pillContainer = if (isOverBudget) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val pillContent = if (isOverBudget) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    val progressColor = if (isOverBudget) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = modifier.fillMaxWidth(),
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
                        text = item.utilizationPercentageFormatted,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold).tabular(),
                        color = pillContent,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            ExpressiveWavyProgressBar(
                progress = item.visualProgress,
                color = progressColor,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )
            Text(
                text = "${TopBudgetsCalculator.formatCompactMoney(item.spentPaise)} / ${TopBudgetsCalculator.formatCompactMoney(item.budgetPaise)}",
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
