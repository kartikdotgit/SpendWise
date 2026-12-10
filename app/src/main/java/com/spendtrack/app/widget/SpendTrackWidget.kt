package com.spendtrack.app.widget

import android.content.Context
import android.content.Intent
import com.spendtrack.app.BuildConfig
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.currentState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.spendtrack.app.MainActivity
import com.spendtrack.app.R
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.security.BiometricPreferences

class SpendTrackWidget : GlanceAppWidget() {

    companion object {
        val SMALL = DpSize(100.dp, 100.dp)
        val MEDIUM = DpSize(220.dp, 100.dp)
        val LARGE = DpSize(220.dp, 220.dp)
        val EXPANDED = DpSize(240.dp, 300.dp)
    }

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(SMALL, MEDIUM, LARGE, EXPANDED)
    )

    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initialSnapshot = WidgetDataProvider.loadSnapshot(context)
        provideContent {
            val refresh = currentState(WIDGET_REFRESH_KEY)
            val isLocked = BiometricPreferences.isEnabled(context)
            val snapshot by produceState(initialSnapshot, refresh, isLocked) {
                value = WidgetDataProvider.loadSnapshot(context)
            }
            GlanceTheme {
                SpendTrackWidgetContent(if (isLocked) WidgetDataProvider.lockedSnapshot() else snapshot)
            }
        }
    }
}

internal fun buildWidgetLaunchIntent(context: Context, action: String?): Intent {
    return Intent(context, MainActivity::class.java).apply {
        this.action = "${BuildConfig.APPLICATION_ID}.widget.${action ?: "home"}"
        if (action != null) {
            putExtra("extra_action", action)
        }
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
}

private fun WidgetSnapshot.resolvedTopBudgets(): List<WidgetBudgetItem> {
    if (topBudgets.isNotEmpty()) return topBudgets
    if (topBudgetName.isBlank()) return emptyList()
    return listOf(
        WidgetBudgetItem(
            categoryName = topBudgetName,
            spentPaise = topBudgetSpentPaise,
            budgetPaise = topBudgetTotalPaise,
            progress = topBudgetProgress,
            percentFormatted = topBudgetPercentFormatted,
            isOverBudget = topBudgetTotalPaise > 0L && topBudgetSpentPaise > topBudgetTotalPaise
        )
    )
}

@Composable
fun SpendTrackWidgetContent(snapshot: WidgetSnapshot) {
    val size = LocalSize.current
    val context = LocalContext.current
    val homeIntent = buildWidgetLaunchIntent(context, action = null)

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(28.dp)
            .clickable(actionStartActivity(homeIntent))
    ) {
        when {
            snapshot.isUnavailable -> {
                Text(
                    text = "SpendWise data unavailable",
                    modifier = GlanceModifier.padding(12.dp),
                    style = TextStyle(color = GlanceTheme.colors.onSurface),
                )
            }
            size.height >= 200.dp && size.width >= 200.dp -> {
                LargeDashboardWidget(
                    snapshot = snapshot,
                    context = context,
                    isExpanded = size.height >= 270.dp
                )
            }
            size.width >= 190.dp -> {
                MediumBannerWidget(snapshot, context)
            }
            else -> {
                SmallCardWidget(snapshot, context)
            }
        }
    }
}

@Composable
private fun SmallCardWidget(snapshot: WidgetSnapshot, context: Context) {
    val addIntent = buildWidgetLaunchIntent(context, "add_transaction")

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .padding(12.dp),
        verticalAlignment = Alignment.Vertical.Top,
        horizontalAlignment = Alignment.Horizontal.Start
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Box(
                modifier = GlanceModifier
                    .size(24.dp)
                    .cornerRadius(12.dp)
                    .background(GlanceTheme.colors.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_spendtrack),
                    contentDescription = "SpendWise",
                    modifier = GlanceModifier.size(15.dp),
                    colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer)
                )
            }
            Spacer(GlanceModifier.width(6.dp))
            Text(
                text = "Today",
                style = TextStyle(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = GlanceTheme.colors.primary
                ),
                maxLines = 1
            )
        }

        Spacer(GlanceModifier.height(6.dp))

        Text(
            text = WidgetDataProvider.formatMoney(snapshot.todaySpentPaise, snapshot.isLocked),
            style = TextStyle(
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                color = GlanceTheme.colors.onSurface
            ),
            maxLines = 1
        )

        Spacer(GlanceModifier.height(2.dp))

        Text(
            text = if (snapshot.isLocked) {
                "Locked · Tap to open"
            } else {
                "Month ${WidgetDataProvider.formatCompactMoney(snapshot.monthSpentPaise)}"
            },
            style = TextStyle(
                fontSize = 10.sp,
                color = GlanceTheme.colors.onSurfaceVariant
            ),
            maxLines = 1
        )

        Spacer(GlanceModifier.defaultWeight())

        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Text(
                text = "Net ${WidgetDataProvider.formatCompactMoney(snapshot.netWorthPaise, snapshot.isLocked)}",
                style = TextStyle(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = GlanceTheme.colors.onSurfaceVariant
                ),
                modifier = GlanceModifier.defaultWeight(),
                maxLines = 1
            )
            Spacer(GlanceModifier.width(6.dp))
            WidgetAddButtonPill(addIntent = addIntent)
        }
    }
}

@Composable
private fun MediumBannerWidget(snapshot: WidgetSnapshot, context: Context) {
    val budgetIntent = buildWidgetLaunchIntent(context, "budgets")
    val budgetsToShow = snapshot.resolvedTopBudgets().take(3)

    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .padding(8.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically
    ) {
        // Left Tonal Overview Card
        Column(
            modifier = GlanceModifier
                .defaultWeight()
                .fillMaxHeight()
                .cornerRadius(20.dp)
                .background(GlanceTheme.colors.surfaceVariant)
                .padding(10.dp),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                Box(
                    modifier = GlanceModifier
                        .size(20.dp)
                        .cornerRadius(10.dp)
                        .background(GlanceTheme.colors.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_spendtrack),
                        contentDescription = null,
                        modifier = GlanceModifier.size(13.dp),
                        colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer)
                    )
                }
                Spacer(GlanceModifier.width(5.dp))
                Text(
                    text = "This Month",
                    style = TextStyle(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = GlanceTheme.colors.onSurfaceVariant
                    ),
                    maxLines = 1
                )
            }
            Spacer(GlanceModifier.height(4.dp))
            Text(
                text = WidgetDataProvider.formatMoney(snapshot.monthSpentPaise, snapshot.isLocked),
                style = TextStyle(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = GlanceTheme.colors.onSurface
                ),
                maxLines = 1
            )
            Spacer(GlanceModifier.height(2.dp))
            Text(
                text = if (snapshot.isLocked) {
                    "Locked · Tap to unlock"
                } else {
                    "Today ${WidgetDataProvider.formatCompactMoney(snapshot.todaySpentPaise)} · Net ${WidgetDataProvider.formatCompactMoney(snapshot.netWorthPaise)}"
                },
                style = TextStyle(
                    fontSize = 9.sp,
                    color = GlanceTheme.colors.onSurfaceVariant
                ),
                maxLines = 2
            )
        }

        Spacer(GlanceModifier.width(8.dp))

        // Right Tonal Top Budgets Card (shows up to 3 budgets)
        Column(
            modifier = GlanceModifier
                .defaultWeight()
                .fillMaxHeight()
                .cornerRadius(20.dp)
                .background(GlanceTheme.colors.primaryContainer)
                .clickable(actionStartActivity(budgetIntent))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.Vertical.Top
        ) {
            WidgetBudgetsHeaderRow(
                count = if (snapshot.isLocked) 0 else budgetsToShow.size,
                titleColor = GlanceTheme.colors.onPrimaryContainer,
                iconTint = GlanceTheme.colors.onPrimaryContainer,
                badgeBackground = GlanceTheme.colors.surface,
                badgeContentColor = GlanceTheme.colors.primary
            )
            Spacer(GlanceModifier.height(3.dp))
            when {
                snapshot.isLocked -> {
                    Text(
                        text = "Locked · Tap to view budgets",
                        style = TextStyle(
                            fontSize = 10.sp,
                            color = GlanceTheme.colors.onPrimaryContainer
                        ),
                        maxLines = 2
                    )
                }
                budgetsToShow.isEmpty() -> {
                    Text(
                        text = "No budgets set · Tap to add",
                        style = TextStyle(
                            fontSize = 10.sp,
                            color = GlanceTheme.colors.onPrimaryContainer
                        ),
                        maxLines = 2
                    )
                }
                else -> {
                    budgetsToShow.forEachIndexed { index, budget ->
                        if (index > 0) {
                            Spacer(GlanceModifier.height(3.dp))
                        }
                        WidgetBudgetRow(
                            budget = budget,
                            compact = true,
                            titleColor = GlanceTheme.colors.onPrimaryContainer,
                            metaColor = GlanceTheme.colors.onPrimaryContainer,
                            trackColor = GlanceTheme.colors.surface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LargeDashboardWidget(
    snapshot: WidgetSnapshot,
    context: Context,
    isExpanded: Boolean
) {
    val addExpenseIntent = buildWidgetLaunchIntent(context, "add_expense")
    val budgetIntent = buildWidgetLaunchIntent(context, "budgets")
    val maxBudgets = if (isExpanded) 4 else 3
    val budgetsToShow = snapshot.resolvedTopBudgets().take(maxBudgets)
    val recentLimit = if (isExpanded) 3 else 1
    val recentToShow = snapshot.recentTransactions.take(recentLimit)

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        // 1. Expressive Header Bar: App Badge + Title/Month + Pill Add Button
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Box(
                modifier = GlanceModifier
                    .size(26.dp)
                    .cornerRadius(13.dp)
                    .background(GlanceTheme.colors.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_spendtrack),
                    contentDescription = "SpendWise",
                    modifier = GlanceModifier.size(16.dp),
                    colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer)
                )
            }
            Spacer(GlanceModifier.width(7.dp))
            Column {
                Text(
                    text = "SpendWise",
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = GlanceTheme.colors.onSurface
                    ),
                    maxLines = 1
                )
                Text(
                    text = snapshot.monthName,
                    style = TextStyle(
                        fontSize = 9.sp,
                        color = GlanceTheme.colors.onSurfaceVariant
                    ),
                    maxLines = 1
                )
            }
            Spacer(GlanceModifier.defaultWeight())
            WidgetAddButtonPill(addIntent = addExpenseIntent)
        }

        Spacer(GlanceModifier.height(6.dp))

        // 2. M3 Expressive Metric Tiles: Today, Month, Net Worth
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            WidgetMetricTile(
                label = "Today",
                value = WidgetDataProvider.formatCompactMoney(snapshot.todaySpentPaise, snapshot.isLocked),
                containerColor = GlanceTheme.colors.surfaceVariant,
                labelColor = GlanceTheme.colors.onSurfaceVariant,
                valueColor = GlanceTheme.colors.onSurface,
                modifier = GlanceModifier.defaultWeight()
            )
            Spacer(GlanceModifier.width(6.dp))
            WidgetMetricTile(
                label = "Month",
                value = WidgetDataProvider.formatCompactMoney(snapshot.monthSpentPaise, snapshot.isLocked),
                containerColor = GlanceTheme.colors.primaryContainer,
                labelColor = GlanceTheme.colors.onPrimaryContainer,
                valueColor = GlanceTheme.colors.primary,
                modifier = GlanceModifier.defaultWeight()
            )
            Spacer(GlanceModifier.width(6.dp))
            WidgetMetricTile(
                label = "Net Worth",
                value = WidgetDataProvider.formatCompactMoney(snapshot.netWorthPaise, snapshot.isLocked),
                containerColor = GlanceTheme.colors.secondaryContainer,
                labelColor = GlanceTheme.colors.onSecondaryContainer,
                valueColor = GlanceTheme.colors.onSecondaryContainer,
                modifier = GlanceModifier.defaultWeight()
            )
        }

        Spacer(GlanceModifier.height(6.dp))

        // 3. Top Budgets Card (Always shows up to 3 budgets in Large, 4 in Expanded)
        Column(
            modifier = GlanceModifier
                .fillMaxWidth()
                .cornerRadius(20.dp)
                .background(GlanceTheme.colors.surfaceVariant)
                .clickable(actionStartActivity(budgetIntent))
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            WidgetBudgetsHeaderRow(
                count = if (snapshot.isLocked) 0 else budgetsToShow.size,
                titleColor = GlanceTheme.colors.onSurface,
                iconTint = GlanceTheme.colors.primary,
                badgeBackground = GlanceTheme.colors.primaryContainer,
                badgeContentColor = GlanceTheme.colors.onPrimaryContainer
            )
            Spacer(GlanceModifier.height(4.dp))
            when {
                snapshot.isLocked -> {
                    Text(
                        text = "Locked · Unlock SpendWise to view budgets",
                        style = TextStyle(fontSize = 10.sp, color = GlanceTheme.colors.onSurfaceVariant),
                        maxLines = 1
                    )
                }
                budgetsToShow.isEmpty() -> {
                    Text(
                        text = "No budgets set yet · Tap to configure",
                        style = TextStyle(fontSize = 10.sp, color = GlanceTheme.colors.onSurfaceVariant),
                        maxLines = 1
                    )
                }
                else -> {
                    budgetsToShow.forEachIndexed { index, budget ->
                        if (index > 0) {
                            Spacer(GlanceModifier.height(if (isExpanded) 5.dp else 3.dp))
                        }
                        WidgetBudgetRow(
                            budget = budget,
                            compact = !isExpanded,
                            titleColor = GlanceTheme.colors.onSurface,
                            metaColor = GlanceTheme.colors.onSurfaceVariant,
                            trackColor = GlanceTheme.colors.surface
                        )
                    }
                }
            }
        }

        // 4. Recent Activity Section
        if (recentToShow.isNotEmpty() && !snapshot.isLocked) {
            Spacer(GlanceModifier.height(6.dp))
            if (isExpanded) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Vertical.CenterVertically
                ) {
                    Text(
                        text = "Recent Activity",
                        style = TextStyle(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = GlanceTheme.colors.onSurfaceVariant
                        ),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.defaultWeight())
                    Text(
                        text = "${recentToShow.size}",
                        style = TextStyle(
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = GlanceTheme.colors.onSurfaceVariant
                        ),
                        maxLines = 1
                    )
                }
                Spacer(GlanceModifier.height(3.dp))
                recentToShow.forEach { tx ->
                    WidgetTransactionRow(tx = tx, isLocked = snapshot.isLocked)
                }
            } else {
                WidgetTransactionRow(tx = recentToShow.first(), isLocked = snapshot.isLocked)
            }
        }
    }
}

@Composable
private fun WidgetAddButtonPill(addIntent: Intent) {
    Box(
        modifier = GlanceModifier
            .cornerRadius(16.dp)
            .background(GlanceTheme.colors.primary)
            .clickable(actionStartActivity(addIntent))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_add),
                contentDescription = "Add Transaction",
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimary),
                modifier = GlanceModifier.size(11.dp)
            )
            Spacer(GlanceModifier.width(4.dp))
            Text(
                text = "Add",
                style = TextStyle(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = GlanceTheme.colors.onPrimary
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun WidgetMetricTile(
    label: String,
    value: String,
    containerColor: ColorProvider,
    labelColor: ColorProvider,
    valueColor: ColorProvider,
    modifier: GlanceModifier = GlanceModifier
) {
    Column(
        modifier = modifier
            .cornerRadius(18.dp)
            .background(containerColor)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = TextStyle(fontSize = 9.sp, color = labelColor),
            maxLines = 1
        )
        Spacer(GlanceModifier.height(1.dp))
        Text(
            text = value,
            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = valueColor),
            maxLines = 1
        )
    }
}

@Composable
private fun WidgetBudgetsHeaderRow(
    count: Int,
    titleColor: ColorProvider,
    iconTint: ColorProvider,
    badgeBackground: ColorProvider,
    badgeContentColor: ColorProvider
) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.Vertical.CenterVertically
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_widget_budget),
            contentDescription = null,
            colorFilter = ColorFilter.tint(iconTint),
            modifier = GlanceModifier.size(11.dp)
        )
        Spacer(GlanceModifier.width(5.dp))
        Text(
            text = "Top Budgets",
            style = TextStyle(
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = titleColor
            ),
            maxLines = 1
        )
        Spacer(GlanceModifier.defaultWeight())
        if (count > 0) {
            Box(
                modifier = GlanceModifier
                    .cornerRadius(10.dp)
                    .background(badgeBackground)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = count.toString(),
                    style = TextStyle(
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = badgeContentColor
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun WidgetBudgetRow(
    budget: WidgetBudgetItem,
    compact: Boolean,
    titleColor: ColorProvider,
    metaColor: ColorProvider,
    trackColor: ColorProvider
) {
    val percentBg = if (budget.isOverBudget) {
        GlanceTheme.colors.errorContainer
    } else {
        GlanceTheme.colors.primaryContainer
    }
    val percentFg = if (budget.isOverBudget) {
        GlanceTheme.colors.onErrorContainer
    } else {
        GlanceTheme.colors.onPrimaryContainer
    }

    Column(modifier = GlanceModifier.fillMaxWidth()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Text(
                text = budget.categoryName,
                style = TextStyle(
                    fontSize = if (compact) 9.sp else 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = titleColor
                ),
                modifier = GlanceModifier.defaultWeight(),
                maxLines = 1
            )
            if (!compact) {
                Spacer(GlanceModifier.width(4.dp))
                Text(
                    text = "${WidgetDataProvider.formatCompactMoney(budget.spentPaise)}/${WidgetDataProvider.formatCompactMoney(budget.budgetPaise)}",
                    style = TextStyle(
                        fontSize = 9.sp,
                        color = metaColor
                    ),
                    maxLines = 1
                )
            }
            Spacer(GlanceModifier.width(4.dp))
            if (compact) {
                Text(
                    text = budget.percentFormatted,
                    style = TextStyle(
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (budget.isOverBudget) GlanceTheme.colors.error else GlanceTheme.colors.primary
                    ),
                    maxLines = 1
                )
            } else {
                Box(
                    modifier = GlanceModifier
                        .cornerRadius(8.dp)
                        .background(percentBg)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = budget.percentFormatted,
                        style = TextStyle(
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = percentFg
                        ),
                        maxLines = 1
                    )
                }
            }
        }
        Spacer(GlanceModifier.height(2.dp))
        WidgetProgressBar(
            progress = budget.progress,
            isOverBudget = budget.isOverBudget,
            trackColor = trackColor,
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(if (compact) 4.dp else 5.dp)
        )
    }
}

@Composable
private fun WidgetTransactionRow(tx: WidgetTransaction, isLocked: Boolean) {
    val isTransfer = tx.transactionType == TransactionType.TRANSFER
    val iconRes = when {
        isTransfer -> R.drawable.ic_widget_transfer
        tx.isExpense -> R.drawable.ic_widget_expense
        else -> R.drawable.ic_widget_income
    }
    val iconBg = when {
        isTransfer -> GlanceTheme.colors.secondaryContainer
        tx.isExpense -> GlanceTheme.colors.errorContainer
        else -> GlanceTheme.colors.primaryContainer
    }
    val iconTint = when {
        isTransfer -> GlanceTheme.colors.onSecondaryContainer
        tx.isExpense -> GlanceTheme.colors.onErrorContainer
        else -> GlanceTheme.colors.onPrimaryContainer
    }
    val prefix = when {
        isTransfer -> ""
        tx.isExpense -> "-"
        else -> "+"
    }
    val amountColor = when {
        isTransfer -> GlanceTheme.colors.onSurfaceVariant
        tx.isExpense -> GlanceTheme.colors.onSurface
        else -> GlanceTheme.colors.primary
    }

    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically
    ) {
        Box(
            modifier = GlanceModifier
                .size(18.dp)
                .cornerRadius(9.dp)
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(iconRes),
                contentDescription = null,
                colorFilter = ColorFilter.tint(iconTint),
                modifier = GlanceModifier.size(10.dp)
            )
        }
        Spacer(GlanceModifier.width(6.dp))
        Text(
            text = tx.description,
            style = TextStyle(
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = GlanceTheme.colors.onSurface
            ),
            modifier = GlanceModifier.defaultWeight(),
            maxLines = 1
        )
        Spacer(GlanceModifier.width(6.dp))
        Text(
            text = if (isLocked) "₹••••" else prefix + WidgetDataProvider.formatMoney(tx.amountPaise),
            style = TextStyle(
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = amountColor
            ),
            maxLines = 1
        )
    }
}

@Composable
private fun WidgetProgressBar(
    progress: Float,
    isOverBudget: Boolean,
    trackColor: ColorProvider,
    modifier: GlanceModifier = GlanceModifier
) {
    val clampedProgress = if (progress <= 0f) 0f else progress.coerceIn(0.02f, 1f)
    val indicatorColor = if (isOverBudget) {
        GlanceTheme.colors.error
    } else {
        GlanceTheme.colors.primary
    }

    LinearProgressIndicator(
        progress = clampedProgress,
        modifier = modifier.cornerRadius(4.dp),
        color = indicatorColor,
        backgroundColor = trackColor
    )
}
