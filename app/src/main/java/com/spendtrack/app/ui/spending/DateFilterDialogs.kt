package com.spendtrack.app.ui.spending

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.components.ExpressiveDateButton
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CustomDateRangeDialog(
    initialStartEpochDay: Long? = null,
    initialEndEpochDay: Long? = null,
    onDismiss: () -> Unit,
    onApply: (startEpochDay: Long, endEpochDay: Long) -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val today = LocalDate.now()
    var startDay by remember { mutableLongStateOf(initialStartEpochDay ?: today.minusDays(7).toEpochDay()) }
    var endDay by remember { mutableLongStateOf(initialEndEpochDay ?: today.toEpochDay()) }
    var pickingForStart by remember { mutableStateOf(false) }
    var pickingForEnd by remember { mutableStateOf(false) }

    val isValid = startDay <= endDay

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Custom Date Range", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Select inclusive start and end dates:", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                ExpressiveDateButton(
                    label = "Start Date",
                    dateText = LocalDate.ofEpochDay(startDay).toString(),
                    onClick = { pickingForStart = true }
                )
                ExpressiveDateButton(
                    label = "End Date",
                    dateText = LocalDate.ofEpochDay(endDay).toString(),
                    onClick = { pickingForEnd = true }
                )
                if (!isValid) {
                    Text(
                        "End date cannot be before start date.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isValid) {
                        haptics.confirm()
                        onApply(startDay, endDay)
                    }
                },
                enabled = isValid,
                shapes = ButtonDefaults.shapes()
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = { haptics.click(); onDismiss() }, shapes = ButtonDefaults.shapes()) {
                Text("Cancel")
            }
        }
    )

    if (pickingForStart) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = LocalDate.ofEpochDay(startDay).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { pickingForStart = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let {
                        startDay = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                    }
                    pickingForStart = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { pickingForStart = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (pickingForEnd) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = LocalDate.ofEpochDay(endDay).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { pickingForEnd = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let {
                        endDay = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                    }
                    pickingForEnd = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { pickingForEnd = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MonthSelectorDialog(
    selectedMonth: YearMonth,
    onDismiss: () -> Unit,
    onSelectMonth: (YearMonth) -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    var displayYear by remember(selectedMonth) { mutableIntStateOf(selectedMonth.year) }
    val currentMonth = YearMonth.now()

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraExtraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header Title + Centered Year Switcher Row
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Select Month",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = { haptics.selection(); displayYear-- },
                            shapes = IconButtonDefaults.shapes(),
                            modifier = Modifier.requiredSize(40.dp)
                        ) {
                            Icon(Icons.Default.ChevronLeft, contentDescription = "Previous Year")
                        }
                        Surface(
                            shape = RoundedCornerShape(100),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "$displayYear",
                                style = MaterialTheme.typography.titleMedium.tabular(),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { haptics.selection(); displayYear++ },
                            shapes = IconButtonDefaults.shapes(),
                            modifier = Modifier.requiredSize(40.dp)
                        ) {
                            Icon(Icons.Default.ChevronRight, contentDescription = "Next Year")
                        }
                    }
                }

                // Month Grid (4 rows of 3 months)
                val months = (1..12).map { YearMonth.of(displayYear, it) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    months.chunked(3).forEach { rowMonths ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowMonths.forEach { ym ->
                                val isSelected = ym == selectedMonth
                                val isCurrent = ym == currentMonth
                                val locale = LocalLocale.current.platformLocale
                                val shortName = ym.month.getDisplayName(TextStyle.SHORT, locale)
                                val monthInteraction = remember { MutableInteractionSource() }

                                Surface(
                                    onClick = {
                                        haptics.confirm()
                                        onSelectMonth(ym)
                                    },
                                    interactionSource = monthInteraction,
                                    shape = if (isSelected) RoundedCornerShape(100) else MaterialTheme.shapes.large,
                                    color = when {
                                        isSelected -> MaterialTheme.colorScheme.primary
                                        isCurrent -> MaterialTheme.colorScheme.surfaceContainerHighest
                                        else -> MaterialTheme.colorScheme.surfaceContainerLow
                                    },
                                    border = if (isCurrent && !isSelected) {
                                        androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                    } else null,
                                    modifier = Modifier
                                        .weight(1f)
                                        .pressScale(monthInteraction)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(vertical = 12.dp)
                                    ) {
                                        Text(
                                            text = shortName,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = when {
                                                isSelected -> MaterialTheme.colorScheme.onPrimary
                                                isCurrent -> MaterialTheme.colorScheme.primary
                                                else -> MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom actions: This Month & Cancel
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = {
                            haptics.confirm()
                            onSelectMonth(currentMonth)
                        },
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text("This Month")
                    }
                    TextButton(onClick = { haptics.click(); onDismiss() }, shapes = ButtonDefaults.shapes()) {
                        Text("Cancel")
                    }
                }
            }
        }
    }
}

