package com.spendtrack.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context.CLIPBOARD_SERVICE
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.spendtrack.app.data.local.BoundedFileReader
import com.spendtrack.app.data.repository.BackupInspectionResult
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.reminders.ReminderLeadTimes
import com.spendtrack.app.reminders.ReminderPreferences
import com.spendtrack.app.ui.FinanceViewModel
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.components.ExpressiveCountBadge
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveSettingsGroupCard
import com.spendtrack.app.ui.components.ExpressiveSettingsRow
import com.spendtrack.app.ui.components.ExpressiveSettingsSectionHeader
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.components.expressiveSegmentShape
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.theme.AppThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class ReminderType { CARD, LOAN }

@Composable
internal fun AppearanceScreen(
    themeMode: AppThemeMode,
    trueBlack: Boolean,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onTrueBlackChange: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Appearance",
                subtitle = "Theme & surface palette",
                onBack = onBack,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }
        item { ExpressiveSettingsSectionHeader("Theme") }
        item {
            ExpressiveSettingsGroupCard {
                AppThemeMode.entries.forEachIndexed { index, mode ->
                    val isSelected = themeMode == mode
                    val shape = expressiveSegmentShape(index, AppThemeMode.entries.size)
                    val rowInteraction = remember { MutableInteractionSource() }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pressScale(rowInteraction, targetScale = SpendTrackMotion.ScaleRow)
                            .clip(shape)
                            .clickable(interactionSource = rowInteraction, indication = null) {
                                haptics.selection()
                                onThemeModeChange(mode)
                            },
                        shape = shape,
                        color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(mode.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                Text(mode.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            RadioButton(
                                selected = isSelected,
                                onClick = { haptics.selection(); onThemeModeChange(mode) }
                            )
                        }
                    }
                }
            }
        }
        item { ExpressiveSettingsSectionHeader("Additional options") }
        item {
            ExpressiveSettingsGroupCard {
                ExpressiveSettingsRow(
                    title = "True black",
                    sub = "Use pure black surfaces when dark theme is active.",
                    icon = Icons.Outlined.Palette,
                    iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconTintColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = expressiveSegmentShape(0, 1),
                    trailing = {
                        Switch(checked = trueBlack, onCheckedChange = { haptics.selection(); onTrueBlackChange(it) })
                    },
                    onClick = { haptics.selection(); onTrueBlackChange(!trueBlack) }
                )
            }
        }
    }
}

@Composable
internal fun AboutScreen(onBack: () -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val clipboard = context.getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    fun copy(label: String, value: String) {
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }
    fun open(uri: String) { runCatching { uriHandler.openUri(uri) } }
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            ExpressiveScreenHeader(
                title = "About",
                onBack = onBack,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                    ExpressiveTonalIconBadge(
                        icon = Icons.Outlined.AccountBalanceWallet,
                        contentDescription = null,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        polygon = MaterialShapes.Cookie9Sided,
                        size = 54.dp,
                        iconSize = 26.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("SpendWise", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("Version $version", style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item { ExpressiveSettingsSectionHeader("Links & resources") }
        item {
            ExpressiveSettingsGroupCard {
                ExpressiveSettingsRow(
                    title = "Read the README",
                    sub = "Project guide and feature details",
                    icon = Icons.Outlined.Info,
                    iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    iconTintColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = expressiveSegmentShape(0, 4),
                    onClick = { haptics.click(); open("https://github.com/kartikdeshpande18/SpendWise#readme") }
                )
                ExpressiveSettingsRow(
                    title = "Latest release",
                    sub = "View the newest app release",
                    icon = Icons.Outlined.Info,
                    iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconTintColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = expressiveSegmentShape(1, 4),
                    onClick = { haptics.click(); open("https://github.com/kartikdeshpande18/SpendWise/releases/latest") }
                )
                ExpressiveSettingsRow(
                    title = "Report an issue",
                    sub = "Open a GitHub issue",
                    icon = Icons.Outlined.Info,
                    iconContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    iconTintColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    shape = expressiveSegmentShape(2, 4),
                    onClick = { haptics.click(); open("https://github.com/kartikdeshpande18/SpendWise/issues/new") }
                )
                ExpressiveSettingsRow(
                    title = "Sponsor",
                    sub = "UPI · kartik.deshpande@slc",
                    icon = Icons.Outlined.Savings,
                    iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconTintColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = expressiveSegmentShape(3, 4),
                    onClick = { haptics.click(); open("upi://pay?pa=kartik.deshpande%40slc&pn=Kartik%20Deshpande&cu=INR") },
                    trailing = {
                        @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                        FilledTonalButton(
                            onClick = { haptics.click(); copy("UPI ID", "kartik.deshpande@slc") },
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text("Copy") }
                    }
                )
            }
        }
        item { ExpressiveSettingsSectionHeader("App info") }
        item {
            ExpressiveSettingsGroupCard {
                ExpressiveSettingsRow(
                    title = "Version",
                    sub = "Tap to copy build version",
                    icon = Icons.Outlined.Info,
                    iconContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    iconTintColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    shape = expressiveSegmentShape(0, 1),
                    trailing = { ExpressiveCountBadge(version) },
                    onClick = { haptics.click(); copy("Version", version) }
                )
            }
        }
    }
}

@Composable
internal fun RemindersScreen(onBack: () -> Unit) {
    val haptics = rememberSpendTrackHaptics()
    val context = LocalContext.current
    var isEnabled by remember { mutableStateOf(ReminderPreferences.isNotificationsEnabled(context)) }
    var cardTimes by remember { mutableStateOf(ReminderPreferences.cardLeadTimes(context)) }
    var loanTimes by remember { mutableStateOf(ReminderPreferences.loanLeadTimes(context)) }
    var editing by remember { mutableStateOf<ReminderType?>(null) }
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Alerts & reminders",
                subtitle = "Lead times for upcoming bills & EMIs",
                onBack = onBack,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }
        item { ExpressiveSettingsSectionHeader("Notification preferences") }
        item {
            ExpressiveSettingsGroupCard {
                ExpressiveSettingsRow(
                    title = "Bill reminders",
                    sub = if (isEnabled) "Notifications enabled" else "Notifications disabled",
                    icon = Icons.Outlined.Notifications,
                    iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconTintColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = expressiveSegmentShape(0, 3),
                    trailing = {
                        Switch(checked = isEnabled, onCheckedChange = {
                            haptics.selection()
                            isEnabled = it
                            ReminderPreferences.setNotificationsEnabled(context, it)
                        })
                    },
                    onClick = {
                        haptics.selection()
                        isEnabled = !isEnabled
                        ReminderPreferences.setNotificationsEnabled(context, isEnabled)
                    }
                )
                ExpressiveSettingsRow(
                    title = "Card reminders",
                    sub = cardTimes.summary(),
                    icon = Icons.Outlined.Notifications,
                    iconContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    iconTintColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    shape = expressiveSegmentShape(1, 3),
                    onClick = { haptics.click(); editing = ReminderType.CARD }
                )
                ExpressiveSettingsRow(
                    title = "Loan reminders",
                    sub = loanTimes.summary(),
                    icon = Icons.Outlined.Notifications,
                    iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    iconTintColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = expressiveSegmentShape(2, 3),
                    onClick = { haptics.click(); editing = ReminderType.LOAN }
                )
            }
        }
    }
    when (editing) {
        ReminderType.CARD -> ReminderConfigDialog("Card reminders", cardTimes, onDismiss = { editing = null }) { value -> haptics.confirm(); ReminderPreferences.saveCardLeadTimes(context, value); cardTimes = value; editing = null }
        ReminderType.LOAN -> ReminderConfigDialog("Loan reminders", loanTimes, onDismiss = { editing = null }) { value -> haptics.confirm(); ReminderPreferences.saveLoanLeadTimes(context, value); loanTimes = value; editing = null }
        null -> Unit
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ReminderConfigDialog(title: String, initial: ReminderLeadTimes, onDismiss: () -> Unit, onSave: (ReminderLeadTimes) -> Unit) {
    var first by remember(initial) { mutableStateOf(initial.firstDays.toString()) }
    var second by remember(initial) { mutableStateOf(initial.secondDays.toString()) }
    val firstDays = first.toIntOrNull()
    val secondDays = second.toIntOrNull()
    val isValid = firstDays != null && secondDays != null && firstDays > 0 && secondDays > 0 && firstDays != secondDays
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Choose two different days before the due date.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(first, { first = it.filter(Char::isDigit) }, Modifier.fillMaxWidth(), label = { Text("First reminder (days before)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                OutlinedTextField(second, { second = it.filter(Char::isDigit) }, Modifier.fillMaxWidth(), label = { Text("Second reminder (days before)") }, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                if (!isValid) Text("Use two different positive day values.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val first = firstDays ?: return@Button
                    val second = secondDays ?: return@Button
                    onSave(ReminderLeadTimes(first, second))
                },
                enabled = isValid,
                shapes = ButtonDefaults.shapes()
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
    )
}

@Composable
internal fun DataScreen(
    viewModel: FinanceViewModel,
    restoreBackupUri: Uri?,
    onRestoreBackupUriConsumed: () -> Unit,
    onPickRestoreBackup: () -> Unit,
    onCreateBackup: (String) -> Unit,
    onBack: () -> Unit,
    onImportStatement: (() -> Unit)? = null,
    onOpenDataHealthAudit: (() -> Unit)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    val context = LocalContext.current
    var pendingRestore by remember { mutableStateOf<String?>(null) }
    var pendingInspection by remember { mutableStateOf<BackupInspectionResult?>(null) }
    var status by remember { mutableStateOf("") }
    var isRestoring by remember { mutableStateOf(false) }
    LaunchedEffect(restoreBackupUri) {
        val uri = restoreBackupUri ?: return@LaunchedEffect
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val text = BoundedFileReader.readUtf8Text(context, uri, BackupRepository.MAX_BACKUP_BYTES)
                text to BackupRepository.inspectBackupText(text)
            }
        }
        result.fold(
            onSuccess = { (rawText, inspection) ->
                pendingRestore = rawText
                pendingInspection = inspection
            },
            onFailure = { status = "Restore failed: ${it.localizedMessage ?: "Unable to inspect backup file"}" }
        )
        onRestoreBackupUriConsumed()
    }
    val actionCount = 2 + (if (onImportStatement != null) 1 else 0) + (if (onOpenDataHealthAudit != null) 1 else 0)
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Data & backup",
                onBack = onBack,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                    ExpressiveTonalIconBadge(
                        icon = Icons.Outlined.Storage,
                        contentDescription = null,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        polygon = MaterialShapes.Cookie9Sided,
                        size = 54.dp,
                        iconSize = 26.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Data Management", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("Nightly backups saved to Documents/SpendWise Backups", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item { ExpressiveSettingsSectionHeader("Backup & restore actions") }
        item {
            ExpressiveSettingsGroupCard {
                var idx = 0
                if (onImportStatement != null) {
                    ExpressiveSettingsRow(
                        title = "Import statement",
                        sub = "Parse bank or credit card statements (PDF)",
                        icon = Icons.Default.FileOpen,
                        iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconTintColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        shape = expressiveSegmentShape(idx++, actionCount),
                        onClick = { haptics.click(); onImportStatement() }
                    )
                }
                ExpressiveSettingsRow(
                    title = "Create backup",
                    sub = "Export unencrypted portable JSON copy — store safely",
                    icon = Icons.Default.CloudUpload,
                    iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconTintColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = expressiveSegmentShape(idx++, actionCount),
                    onClick = {
                        haptics.click()
                        viewModel.exportBackup { result ->
                            result.onSuccess(onCreateBackup).onFailure { status = "Backup failed: ${it.localizedMessage ?: "Unable to create backup"}" }
                        }
                    }
                )
                ExpressiveSettingsRow(
                    title = "Restore backup",
                    sub = "Restore accounts and transactions from a JSON file",
                    icon = Icons.Outlined.Storage,
                    iconContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    iconTintColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    shape = expressiveSegmentShape(idx++, actionCount),
                    onClick = {
                        haptics.click()
                        runCatching { onPickRestoreBackup() }
                            .onFailure { status = "Unable to open file picker: ${it.localizedMessage ?: "Try again"}" }
                    }
                )
                if (onOpenDataHealthAudit != null) {
                    ExpressiveSettingsRow(
                        title = "Data Health & Balance Audit",
                        sub = "Verify balances, interest continuity, categories & orphans",
                        icon = Icons.Outlined.Info,
                        iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconTintColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        shape = expressiveSegmentShape(idx, actionCount),
                        onClick = { haptics.click(); onOpenDataHealthAudit() }
                    )
                }
            }
        }

        if (status.isNotBlank()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    }
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    pendingRestore?.let { text ->
        val inspection = pendingInspection
        val hasTrailing = inspection?.hadTrailingGarbage == true
        AlertDialog(
            onDismissRequest = { if (!isRestoring) { pendingRestore = null; pendingInspection = null } },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    if (hasTrailing) "Recover corrupted backup?" else "Restore backup?",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (inspection != null && inspection.hadTrailingGarbage) {
                        Text(
                            "Detected ${inspection.trailingByteCount} trailing garbage bytes after the valid JSON end (likely caused by an earlier non-truncating file overwrite).",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "SpendWise verified the valid JSON prefix up to byte ${inspection.validEndIndex}. Sanitize & recover clean data? This replaces current local data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text("This replaces the current local data.")
                    }
                }
            },
            confirmButton = {
                Button(
                    {
                        isRestoring = true
                        viewModel.restoreBackup(text, sanitizeTrailingGarbage = hasTrailing) { result ->
                            isRestoring = false
                            status = result.fold(
                                onSuccess = {
                                    if (hasTrailing) "Sanitized trailing garbage & restored backup"
                                    else "Backup restored"
                                },
                                onFailure = { "Restore failed: ${it.localizedMessage ?: "Invalid backup"}" }
                            )
                            pendingRestore = null
                            pendingInspection = null
                        }
                    },
                    enabled = !isRestoring,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(
                        when {
                            isRestoring -> "Restoring…"
                            hasTrailing -> "Sanitize & Recover"
                            else -> "Restore"
                        }
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { if (!isRestoring) { pendingRestore = null; pendingInspection = null } },
                    enabled = !isRestoring,
                    shapes = ButtonDefaults.shapes()
                ) { Text("Cancel") }
            }
        )
    }
}
