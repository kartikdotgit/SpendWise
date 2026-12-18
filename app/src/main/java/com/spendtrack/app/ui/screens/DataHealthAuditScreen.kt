package com.spendtrack.app.ui.screens

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.data.repository.DataHealthReport
import com.spendtrack.app.domain.formatMaskedMoney
import com.spendtrack.app.domain.formatMaskedTransactionTitle
import com.spendtrack.app.ui.FinanceViewModel
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.components.ExpressiveCountBadge
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.domain.money
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DataHealthAuditScreen(
    viewModel: FinanceViewModel,
    onCreateBackup: () -> Unit,
    onBack: () -> Unit,
    bottomContentPadding: Dp = 8.dp,
    applyStatusBarPadding: Boolean = true,
    onSettings: (() -> Unit)? = null,
    amountsHiddenOverride: Boolean? = null,
) {
    val context = LocalContext.current
    val observedHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val amountsHidden = amountsHiddenOverride ?: observedHidden
    val haptics = rememberSpendTrackHaptics()
    val scope = rememberCoroutineScope()
    val dateFmt = remember { DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH) }
    var report by remember { mutableStateOf<DataHealthReport?>(null) }
    var isScanning by remember { mutableStateOf(true) }
    var isRepairing by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    fun refreshAudit() {
        isScanning = true
        scope.launch {
            viewModel.auditDataHealth()
                .onSuccess {
                    report = it
                    isScanning = false
                }
                .onFailure { err ->
                    isScanning = false
                    statusMessage = "Audit failed: ${err.localizedMessage ?: "Unknown error"}"
                }
        }
    }

    LaunchedEffect(Unit) {
        refreshAudit()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .then(if (applyStatusBarPadding) Modifier.statusBarsPadding() else Modifier)
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Data Health & Audit",
                subtitle = "100% offline ledger & integrity check",
                onBack = if (onSettings == null) onBack else null,
                trailingContent = if (onSettings != null) {
                    {
                        val settingsInteraction = remember { MutableInteractionSource() }
                        FilledTonalIconButton(
                            onClick = { haptics.selection(); onSettings() },
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            interactionSource = settingsInteraction,
                            modifier = Modifier
                                .size(48.dp)
                                .pressScale(settingsInteraction, targetScale = SpendTrackMotion.ScaleIcon)
                        ) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                        }
                    }
                } else null,
            )
        }

        val currentReport = report
        item {
            val healthy = currentReport?.isHealthy == true
            val heroBg = when {
                isScanning -> MaterialTheme.colorScheme.surfaceContainerHigh
                healthy -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.errorContainer
            }
            val heroFg = when {
                isScanning -> MaterialTheme.colorScheme.onSurface
                healthy -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onErrorContainer
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraExtraLarge,
                colors = CardDefaults.cardColors(containerColor = heroBg),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        ExpressiveTonalIconBadge(
                            icon = when {
                                isScanning -> Icons.Outlined.HealthAndSafety
                                healthy -> Icons.Default.CheckCircle
                                else -> Icons.Outlined.Warning
                            },
                            contentDescription = null,
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                            contentColor = heroFg,
                            polygon = MaterialShapes.Cookie9Sided,
                            size = 52.dp,
                            iconSize = 26.dp,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = when {
                                    isScanning -> "Scanning local database…"
                                    healthy -> "Ledger & Integrity Healthy"
                                    else -> "${currentReport?.totalIssueCount ?: 0} Integrity Issues Detected"
                                },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = heroFg,
                            )
                            Text(
                                text = if (healthy) {
                                    "All balances, daily interest accruals, category directions, and references match cleanly."
                                } else {
                                    "Inspect findings below or run one-tap atomic repair inside Room."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = heroFg.copy(alpha = 0.85f),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (currentReport != null && !currentReport.isHealthy) {
                            Button(
                                onClick = {
                                    haptics.click()
                                    isRepairing = true
                                    statusMessage = null
                                    viewModel.repairDataHealth { res ->
                                        isRepairing = false
                                        res.onSuccess { summary ->
                                            haptics.confirm()
                                            statusMessage = buildString {
                                                append("Repaired ${summary.totalRepairedItems} items: ")
                                                val parts = listOfNotNull(
                                                    summary.interestDaysBackfilled.takeIf { it > 0 }?.let { "$it interest days (+${formatMaskedMoney(summary.interestAddedPaise, amountsHidden)})" },
                                                    summary.interestDatesAligned.takeIf { it > 0 }?.let { "$it date-shifted entries" },
                                                    summary.categoryMismatchesFixed.takeIf { it > 0 }?.let { "$it category mismatches" },
                                                    summary.orphanedCategoriesFixed.takeIf { it > 0 }?.let { "$it orphaned categories" },
                                                    summary.malformedOwedFixed.takeIf { it > 0 }?.let { "$it settlement links" },
                                                    summary.orphanedOccurrencesRemoved.takeIf { it > 0 }?.let { "$it orphaned occurrences" },
                                                    summary.cardPaymentsPaired.takeIf { it > 0 }?.let { "$it card payments" },
                                                )
                                                append(if (parts.isEmpty()) "all verified." else parts.joinToString(", "))
                                            }
                                            refreshAudit()
                                        }.onFailure { err ->
                                            haptics.reject()
                                            statusMessage = "Repair failed: ${err.localizedMessage ?: "Unknown error"}"
                                        }
                                    }
                                },
                                enabled = !isRepairing && !isScanning,
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (isRepairing) "Repairing…" else "Repair All Issues")
                            }
                        } else {
                            FilledTonalButton(
                                onClick = { haptics.click(); refreshAudit() },
                                enabled = !isScanning && !isRepairing,
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Re-scan")
                            }
                        }
                        FilledTonalButton(
                            onClick = {
                                haptics.click()
                                onCreateBackup()
                            },
                            enabled = !isRepairing,
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Backup")
                        }
                    }
                }
            }
        }

        statusMessage?.let { msg ->
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }

        if (currentReport != null) {
            // Check 1: Account Balance vs Transaction Ledger Sum
            item {
                val flagged = currentReport.flaggedBalanceAudits
                AuditSectionCard(
                    title = "1. Account Balance vs Ledger Sum",
                    icon = Icons.Outlined.AccountBalanceWallet,
                    issueCount = flagged.size,
                ) {
                    if (flagged.isEmpty()) {
                        Text(
                            text = "All ${currentReport.balanceAudits.size} accounts reconcile cleanly with transaction totals.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        flagged.forEach { item ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${item.account.name} · ${item.summaryNote}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Stored ${formatMaskedMoney(item.storedBalancePaise, amountsHidden)} · Ledger ${formatMaskedMoney(item.ledgerNetPaise, amountsHidden)} · Implied open ${formatMaskedMoney(item.impliedOpeningPaise, amountsHidden)}",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (item.missingInterestPaise > 0L) {
                                    Text(
                                        text = "Missing daily interest: +${formatMaskedMoney(item.missingInterestPaise, amountsHidden)}",
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                if (item.unpairedCardPaymentPaise != 0L) {
                                    Text(
                                        text = "Unpaired card payment delta: ${formatMaskedMoney(item.unpairedCardPaymentPaise, amountsHidden)}",
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Check 2: Daily Interest Continuity
            item {
                AuditSectionCard(
                    title = "2. Daily Interest Continuity",
                    icon = Icons.Outlined.Savings,
                    issueCount = currentReport.interestIssues.size,
                ) {
                    if (currentReport.interestIssues.isEmpty()) {
                        Text(
                            text = "No missing accrual gaps or shifted posting dates detected.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        currentReport.interestIssues.forEach { issue ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = issue.account.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (issue.missingDaysCount > 0) {
                                    val span = if (issue.firstMissingDate != null && issue.lastMissingDate != null) {
                                        " (${issue.firstMissingDate.format(dateFmt)} to ${issue.lastMissingDate.format(dateFmt)})"
                                    } else ""
                                    Text(
                                        text = "Missing ${issue.missingDaysCount} days$span · +${formatMaskedMoney(issue.missingInterestPaise, amountsHidden)}",
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                if (issue.shiftedDatesCount > 0) {
                                    Text(
                                        text = "${issue.shiftedDatesCount} date-shifted interest row(s) not on accrual + 1 day",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Check 3: Category Direction Mismatches & Orphaned Categories
            item {
                val catIssueCount = currentReport.categoryMismatches.size + currentReport.orphanedCategoryReferences.size
                AuditSectionCard(
                    title = "3. Category Direction & Reference Validation",
                    icon = Icons.Outlined.Category,
                    issueCount = catIssueCount,
                ) {
                    if (catIssueCount == 0) {
                        Text(
                            text = "Every Income and Expense transaction matches a valid category.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        currentReport.categoryMismatches.take(6).forEach { mismatch ->
                            val dateStr = LocalDate.ofEpochDay(mismatch.transaction.dateEpochDay).format(dateFmt)
                            val targetLabel = mismatch.suggestedCategory?.let {
                                "${it.name} (#${it.id}, ${if (it.isIncomeCategory) "Income" else "Expense"})"
                            } ?: "Re-categorize"
                            val mismatchDesc = formatMaskedTransactionTitle(
                                transaction = mismatch.transaction,
                                amountsHidden = amountsHidden,
                                fallback = "Transaction",
                            )
                            Text(
                                text = "$mismatchDesc · $dateStr · ${formatMaskedMoney(mismatch.transaction.amountPaise, amountsHidden)} -> remap '${mismatch.currentCategory.name}' (#${mismatch.currentCategory.id}) to $targetLabel",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (currentReport.categoryMismatches.size > 6) {
                            Text(
                                text = "… and ${currentReport.categoryMismatches.size - 6} more mismatches",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        currentReport.orphanedCategoryReferences.take(6).forEach { orphan ->
                            val targetLabel = orphan.suggestedCategory?.let {
                                "${it.name} (#${it.id})"
                            } ?: "Fallback category"
                            Text(
                                text = "Orphaned ${orphan.entityType}: ${orphan.description} (#${orphan.orphanedCategoryId}) -> remap to $targetLabel",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (currentReport.orphanedCategoryReferences.size > 6) {
                            Text(
                                text = "… and ${currentReport.orphanedCategoryReferences.size - 6} more orphaned categories",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Check 4: Referential Integrity & Peer Settlements
            item {
                val refIssueCount = currentReport.orphanedRecurringOccurrences.size +
                    currentReport.unpairedCardPayments.size +
                    currentReport.malformedOwedRows.size
                AuditSectionCard(
                    title = "4. Referential Integrity & Settlements",
                    icon = Icons.Outlined.LinkOff,
                    issueCount = refIssueCount,
                ) {
                    if (refIssueCount == 0) {
                        Text(
                            text = "No orphaned recurring occurrences, unpaired card payments, or duplicate settlements.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        currentReport.orphanedRecurringOccurrences.forEach { orphan ->
                            val occDate = LocalDate.ofEpochDay(orphan.occurrence.occurrenceEpochDay).format(dateFmt)
                            Text(
                                text = "Orphaned recurring occurrence #${orphan.occurrence.id} ($occDate): ${orphan.reason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        currentReport.unpairedCardPayments.forEach { unpaired ->
                            val cp = unpaired.cardPayment
                            val payDate = LocalDate.ofEpochDay(cp.dateEpochDay).format(dateFmt)
                            val canBackfill = cp.sourceAccountId > 0L && cp.sourceAccountId != cp.cardAccountId
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "${unpaired.sourceAccountName} -> ${unpaired.cardAccountName}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "$payDate · ${formatMaskedMoney(cp.amountPaise, amountsHidden)} · No matching transfer in ledger",
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                haptics.click()
                                                isRepairing = true
                                                statusMessage = null
                                                viewModel.deleteUnpairedCardPayment(cp.id) { res ->
                                                    isRepairing = false
                                                    res.onSuccess { deleted ->
                                                        if (deleted) haptics.confirm() else haptics.click()
                                                        statusMessage = if (deleted) {
                                                            "Deleted stale card payment #${cp.id} (${formatMaskedMoney(cp.amountPaise, amountsHidden)} on $payDate)."
                                                        } else {
                                                            "Card payment #${cp.id} was already removed."
                                                        }
                                                        refreshAudit()
                                                    }.onFailure { err ->
                                                        haptics.reject()
                                                        statusMessage = "Delete failed: ${err.localizedMessage ?: "Unknown error"}"
                                                    }
                                                }
                                            },
                                            enabled = !isRepairing && !isScanning,
                                            shapes = ButtonDefaults.shapes(),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                contentColor = MaterialTheme.colorScheme.error,
                                            ),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text("Delete stale record")
                                        }
                                        if (canBackfill) {
                                            FilledTonalButton(
                                                onClick = {
                                                    haptics.click()
                                                    isRepairing = true
                                                    statusMessage = null
                                                    viewModel.backfillUnpairedCardPayment(cp.id) { res ->
                                                        isRepairing = false
                                                        res.onSuccess { txId ->
                                                            if (txId != null) haptics.confirm() else haptics.click()
                                                            statusMessage = if (txId != null) {
                                                                "Backfilled transfer #$txId for ${formatMaskedMoney(cp.amountPaise, amountsHidden)} on $payDate."
                                                            } else {
                                                                "Card payment #${cp.id} was not found."
                                                            }
                                                            refreshAudit()
                                                        }.onFailure { err ->
                                                            haptics.reject()
                                                            statusMessage = "Backfill failed: ${err.localizedMessage ?: "Unknown error"}"
                                                        }
                                                    }
                                                },
                                                enabled = !isRepairing && !isScanning,
                                                shapes = ButtonDefaults.shapes(),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Text("Backfill transfer")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        currentReport.malformedOwedRows.forEach { malformed ->
                            Text(
                                text = "Ledger '${malformed.owed.personName}' (#${malformed.owed.id}, ${formatMaskedMoney(malformed.owed.amountPaise, amountsHidden)}): ${malformed.reason}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditSectionCard(
    title: String,
    icon: ImageVector,
    issueCount: Int,
    content: @Composable () -> Unit,
) {
    val isHealthy = issueCount == 0
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isHealthy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                ExpressiveCountBadge(
                    text = if (isHealthy) "Healthy" else "$issueCount issue${if (issueCount == 1) "" else "s"}",
                    containerColor = if (isHealthy) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                    contentColor = if (isHealthy) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            content()
        }
    }
}
