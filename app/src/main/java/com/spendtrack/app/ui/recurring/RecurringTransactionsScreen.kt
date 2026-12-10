package com.spendtrack.app.ui.recurring

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.spendtrack.app.data.local.*
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveConnectedButtonGroup
import com.spendtrack.app.ui.components.ExpressiveDateButton
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.formatEpochDate
import com.spendtrack.app.domain.formatIndianMoney
import com.spendtrack.app.domain.parsePaise
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RecurringTransactionsScreen(
    recurringTransactions: List<RecurringTransactionEntity>,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    onBack: () -> Unit,
    onAddNew: () -> Unit,
    onToggleEnable: (id: Long, isEnabled: Boolean) -> Unit,
    onUpdate: (RecurringTransactionEntity) -> Unit,
    onDelete: (RecurringTransactionEntity) -> Unit,
    bottomContentPadding: Dp = 16.dp,
    applyStatusBarPadding: Boolean = true,
    onSettings: (() -> Unit)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    var selectedTab by remember { mutableIntStateOf(0) } // 0: Active, 1: Paused
    var editingSchedule by remember { mutableStateOf<RecurringTransactionEntity?>(null) }
    var scheduleToDelete by remember { mutableStateOf<RecurringTransactionEntity?>(null) }

    val (activeSchedules, pausedSchedules) = remember(recurringTransactions) {
        val active = ArrayList<RecurringTransactionEntity>()
        val paused = ArrayList<RecurringTransactionEntity>()
        for (r in recurringTransactions) {
            if (r.isEnabled) active.add(r) else paused.add(r)
        }
        active to paused
    }
    val accountMap = remember(accounts) { accounts.associateBy { it.id } }
    val categoryMap = remember(categories) { categories.associateBy { it.id } }
    val displayedList = if (selectedTab == 0) activeSchedules else pausedSchedules

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .then(if (applyStatusBarPadding) Modifier.statusBarsPadding() else Modifier)
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Recurring transactions",
                subtitle = "${activeSchedules.size} active schedules",
                titleStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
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
                                .size(44.dp)
                                .pressScale(settingsInteraction, targetScale = SpendTrackMotion.ScaleIcon)
                        ) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                        }
                    }
                } else null
            )
        }

        item {
            val reducedMotion = rememberReducedMotionEnabled()
            Card(
                modifier = Modifier.fillMaxWidth().animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ExpressiveTonalIconBadge(
                        icon = Icons.Outlined.Repeat,
                        contentDescription = null,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        polygon = MaterialShapes.Cookie12Sided,
                        size = 46.dp,
                        iconSize = 22.dp
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Scheduled commitments", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "${activeSchedules.size} Active · ${pausedSchedules.size} Paused",
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Transactions generate automatically on their scheduled dates.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        item {
            val addInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = {
                    haptics.click()
                    onAddNew()
                },
                shapes = ButtonDefaults.shapes(),
                interactionSource = addInteraction,
                modifier = Modifier.fillMaxWidth().height(50.dp).pressScale(addInteraction)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add recurring schedule")
            }
        }

        item {
            ExpressiveConnectedButtonGroup(
                options = listOf(0, 1),
                selected = selectedTab,
                onSelect = { selectedTab = it },
                label = { if (it == 0) "Active (${activeSchedules.size})" else "Paused (${pausedSchedules.size})" },
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (displayedList.isEmpty()) {
            item {
                ExpressiveEmptyStateCard(
                    title = if (selectedTab == 0) "No active recurring schedules" else "No paused recurring schedules",
                    message = "Tap 'Add Recurring Schedule' above to automate regular expenses, income, or transfers.",
                    icon = Icons.Outlined.Repeat
                )
            }
        }

        items(displayedList, key = { it.id }) { schedule ->
            val account = accountMap[schedule.accountId]
            val destAccount = schedule.destinationAccountId?.let { accountMap[it] }
            val category = categoryMap[schedule.categoryId]

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                schedule.description.ifBlank { "Recurring Transaction" },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 10.dp)
                            )
                            Text(
                                money(schedule.amountPaise),
                                style = MaterialTheme.typography.titleMedium.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = when (schedule.type) {
                                    TransactionType.INCOME -> MaterialTheme.colorScheme.primary
                                    TransactionType.EXPENSE -> MaterialTheme.colorScheme.onSurface
                                    TransactionType.TRANSFER -> MaterialTheme.colorScheme.secondary
                                },
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        val subtitle = when (schedule.type) {
                            TransactionType.TRANSFER -> "Transfer: ${account?.name ?: "Account"} → ${destAccount?.name ?: "Account"}"
                            TransactionType.INCOME -> "Income · ${account?.name ?: "Account"} · ${category?.name ?: "Category"}"
                            TransactionType.EXPENSE -> "Expense · ${account?.name ?: "Account"} · ${category?.name ?: "Category"}"
                        }
                        Text(
                            subtitle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    val recurrenceSummary = RecurringTransactionScheduler.formatRecurrenceSummary(
                        frequency = schedule.frequency,
                        startDate = LocalDate.ofEpochDay(schedule.startDateEpochDay),
                        endDate = schedule.endDateEpochDay?.let { LocalDate.ofEpochDay(it) }
                    )

                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = recurrenceSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Surface(
                                shape = RoundedCornerShape(100),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "Next: ${formatDate(schedule.nextOccurrenceEpochDay)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold).tabular(),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Switch(
                                checked = schedule.isEnabled,
                                onCheckedChange = { isChecked ->
                                    haptics.selection()
                                    onToggleEnable(schedule.id, isChecked)
                                }
                            )
                            Text(
                                if (schedule.isEnabled) "Active" else "Paused",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (schedule.isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilledTonalIconButton(
                                onClick = {
                                    haptics.click()
                                    editingSchedule = schedule
                                },
                                shapes = IconButtonDefaults.shapes(),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit schedule", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            FilledTonalIconButton(
                                onClick = {
                                    haptics.reject()
                                    scheduleToDelete = schedule
                                },
                                shapes = IconButtonDefaults.shapes(),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                                    contentColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete schedule")
                            }
                        }
                    }
                }
            }
        }
    }

    // Delete Confirmation Dialog
    scheduleToDelete?.let { schedule ->
        AlertDialog(
            onDismissRequest = { scheduleToDelete = null },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Delete recurring schedule?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text("This will stop future recurring occurrences. Transactions already created by this schedule will NOT be deleted.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptics.confirm()
                        onDelete(schedule)
                        scheduleToDelete = null
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { scheduleToDelete = null }, shapes = ButtonDefaults.shapes()) {
                    Text("Cancel")
                }
            }
        )
    }

    // Edit Schedule Dialog
    editingSchedule?.let { schedule ->
        EditRecurringScheduleDialog(
            schedule = schedule,
            onDismiss = { editingSchedule = null },
            onSave = { updated ->
                haptics.confirm()
                onUpdate(updated)
                editingSchedule = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EditRecurringScheduleDialog(
    schedule: RecurringTransactionEntity,
    onDismiss: () -> Unit,
    onSave: (RecurringTransactionEntity) -> Unit
) {
    val haptics = rememberSpendTrackHaptics()
    var description by remember(schedule.id) { mutableStateOf(schedule.description) }
    var amountText by remember(schedule.id) { mutableStateOf("%.2f".format(Locale.US, schedule.amountPaise / 100.0)) }
    var frequency by remember(schedule.id) { mutableStateOf(schedule.frequency) }
    var hasEndDate by remember(schedule.id) { mutableStateOf(schedule.endDateEpochDay != null) }
    var endDateEpochDay by remember(schedule.id) {
        mutableLongStateOf(schedule.endDateEpochDay ?: LocalDate.now().plusMonths(6).toEpochDay())
    }
    var showEndDatePicker by remember { mutableStateOf(false) }

    val amountPaise = parsePaise(amountText) ?: 0L
    val canSave = description.isNotBlank() && amountPaise > 0 && (!hasEndDate || endDateEpochDay >= schedule.startDateEpochDay)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .systemBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = MaterialTheme.shapes.extraExtraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Edit Recurring Schedule",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Changes apply to future occurrences only. Historical transactions already generated will not be modified.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Description") },
                        shape = MaterialTheme.shapes.medium,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text("Amount (₹)") },
                        shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Frequency", style = MaterialTheme.typography.labelLarge)
                    RecurrenceFrequencySelector(
                        selectedFrequency = frequency,
                        onFrequencySelected = { frequency = it }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Set end date", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = hasEndDate, onCheckedChange = { haptics.selection(); hasEndDate = it })
                    }
                    if (hasEndDate) {
                        ExpressiveDateButton(
                            label = "End date",
                            dateText = formatDate(endDateEpochDay),
                            onClick = { showEndDatePicker = true }
                        )
                    }
                    val summary = RecurringTransactionScheduler.formatRecurrenceSummary(
                        frequency = frequency,
                        startDate = LocalDate.ofEpochDay(schedule.startDateEpochDay),
                        endDate = if (hasEndDate) LocalDate.ofEpochDay(endDateEpochDay) else null
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                            Text("Cancel")
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val updated = schedule.copy(
                                    description = description.trim(),
                                    amountPaise = amountPaise,
                                    frequency = frequency,
                                    endDateEpochDay = if (hasEndDate) endDateEpochDay else null
                                )
                                onSave(updated)
                            },
                            enabled = canSave,
                            shapes = ButtonDefaults.shapes()
                        ) {
                            Text("Save")
                        }
                    }
                }
            }
        }
    }

    if (showEndDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = LocalDate.ofEpochDay(endDateEpochDay).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showEndDatePicker = false },
            confirmButton = {
                TextButton({
                    haptics.confirm()
                    pickerState.selectedDateMillis?.let {
                        endDateEpochDay = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                    }
                    showEndDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton({ showEndDatePicker = false }) { Text("Cancel") }
            }
        ) { DatePicker(state = pickerState) }
    }
}

private fun money(paise: Long) = formatIndianMoney(paise)

private fun formatDate(epochDay: Long): String = formatEpochDate(epochDay)
