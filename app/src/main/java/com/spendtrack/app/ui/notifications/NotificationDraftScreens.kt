package com.spendtrack.app.ui.notifications

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.spendtrack.app.data.local.*
import com.spendtrack.app.notifications.*
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.components.*
import com.spendtrack.app.ui.formatIndianMoney
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PendingDraftsBanner(
    pendingCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (pendingCount <= 0) return
    val haptics = rememberSpendTrackHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val countText = if (pendingCount == 1) {
        "1 transaction draft to review"
    } else {
        "$pendingCount transaction drafts to review"
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleRow)
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable(interactionSource = interactionSource, indication = null) {
                haptics.click()
                onClick()
            },
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = colors.secondaryContainer.copy(alpha = 0.65f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ExpressiveTonalIconBadge(
                icon = Icons.Outlined.NotificationsActive,
                contentDescription = null,
                containerColor = colors.primary.copy(alpha = 0.14f),
                contentColor = colors.primary,
                polygon = MaterialShapes.Cookie9Sided,
                size = 40.dp,
                iconSize = 19.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = countText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Tap to approve, edit, or dismiss",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSecondaryContainer.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(100),
                color = colors.surfaceContainerLowest.copy(alpha = 0.85f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Review",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TransactionDraftsScreen(
    drafts: List<PendingTransactionEntity>,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    defaultAccountId: Long?,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onApprove: (Long) -> Unit,
    onEdit: (PendingTransactionEntity) -> Unit,
    onDismiss: (Long) -> Unit,
    onIgnoreSimilar: (Long, String, String?) -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val accountMap = remember(accounts) { accounts.associateBy { it.id } }
    val categoryMap = remember(categories) { categories.associateBy { it.id } }
    val fallbackAccount = remember(accounts, defaultAccountId) {
        defaultAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
            ?: accounts.firstOrNull { !it.isCreditCard }
            ?: accounts.firstOrNull()
    }
    var muteTargetDraft by remember { mutableStateOf<PendingTransactionEntity?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Transaction Drafts",
                subtitle = if (drafts.isEmpty()) "All caught up" else "${drafts.size} awaiting review",
                onBack = onBack,
                trailingContent = {
                    val settingsInt = remember { MutableInteractionSource() }
                    FilledTonalIconButton(
                        onClick = {
                            haptics.click()
                            onOpenSettings()
                        },
                        shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        interactionSource = settingsInt,
                        modifier = Modifier
                            .size(44.dp)
                            .pressScale(settingsInt, SpendTrackMotion.ScaleIcon)
                    ) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Auto-Draft Settings", modifier = Modifier.size(20.dp))
                    }
                }
            )
        }

        if (drafts.isEmpty()) {
            item {
                ExpressiveEmptyStateCard(
                    title = "No Pending Drafts",
                    message = "Captured bank SMS and UPI alerts appear here as drafts until you approve or dismiss them.",
                    icon = Icons.Outlined.NotificationsNone,
                    actionLabel = "Auto-Draft Settings",
                    onAction = onOpenSettings
                )
            }
        } else {
            items(drafts, key = { it.id }) { draft ->
                TransactionDraftCard(
                    draft = draft,
                    matchedAccount = draft.matchedAccountId?.let { accountMap[it] },
                    destinationAccount = draft.destinationAccountId?.let { accountMap[it] },
                    fallbackAccount = fallbackAccount,
                    suggestedCategory = draft.suggestedCategoryId?.let { categoryMap[it] },
                    onApprove = {
                        haptics.confirm()
                        onApprove(draft.id)
                    },
                    onEdit = {
                        haptics.click()
                        onEdit(draft)
                    },
                    onDismiss = {
                        haptics.selection()
                        onDismiss(draft.id)
                    },
                    onIgnoreSimilar = {
                        haptics.click()
                        muteTargetDraft = draft
                    }
                )
            }
        }
    }

    muteTargetDraft?.let { target ->
        IgnoreSimilarAlertsDialog(
            draft = target,
            onDismiss = { muteTargetDraft = null },
            onConfirm = { keyword, onlyThisApp ->
                haptics.confirm()
                onIgnoreSimilar(target.id, keyword, if (onlyThisApp) target.sourcePackage else null)
                muteTargetDraft = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TransactionDraftCard(
    draft: PendingTransactionEntity,
    matchedAccount: AccountEntity?,
    destinationAccount: AccountEntity?,
    fallbackAccount: AccountEntity?,
    suggestedCategory: CategoryEntity?,
    onApprove: () -> Unit,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
    onIgnoreSimilar: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    var previewExpanded by remember(draft.id) { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

    val typeLabel = when (draft.type) {
        TransactionType.EXPENSE -> "Expense"
        TransactionType.INCOME -> "Income"
        TransactionType.TRANSFER -> "Transfer"
    }
    val amountText = when (draft.type) {
        TransactionType.INCOME -> "+${formatIndianMoney(draft.amountPaise)}"
        TransactionType.TRANSFER -> formatIndianMoney(draft.amountPaise)
        TransactionType.EXPENSE -> "−${formatIndianMoney(draft.amountPaise)}"
    }
    val amountColor = when (draft.type) {
        TransactionType.INCOME -> colors.primary
        TransactionType.TRANSFER -> colors.secondary
        TransactionType.EXPENSE -> colors.onSurface
    }
    val typeContainer = when (draft.type) {
        TransactionType.INCOME -> colors.primaryContainer
        TransactionType.TRANSFER -> colors.secondaryContainer
        TransactionType.EXPENSE -> colors.surfaceContainerHigh
    }
    val typeContent = when (draft.type) {
        TransactionType.INCOME -> colors.onPrimaryContainer
        TransactionType.TRANSFER -> colors.onSecondaryContainer
        TransactionType.EXPENSE -> colors.onSurfaceVariant
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Meta Row: Source App, Type Pill, Time, Overflow Menu
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    DraftPill(
                        text = AllowlistedApps.displayName(draft.sourcePackage),
                        containerColor = colors.surfaceContainerHigh,
                        contentColor = colors.onSurfaceVariant
                    )
                    DraftPill(
                        text = typeLabel,
                        containerColor = typeContainer,
                        contentColor = typeContent
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = formatDraftTimestamp(draft.postedAt),
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = colors.onSurfaceVariant
                    )
                    Box {
                        IconButton(
                            onClick = {
                                haptics.selection()
                                menuExpanded = true
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = "More draft actions",
                                modifier = Modifier.size(18.dp),
                                tint = colors.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Ignore Similar Alerts") },
                                leadingIcon = { Icon(Icons.Outlined.NotificationsOff, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onIgnoreSimilar()
                                }
                            )
                        }
                    }
                }
            }

            // Merchant + Amount Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = draft.merchantName.ifBlank { "Transaction" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                )
                Text(
                    text = amountText,
                    style = MaterialTheme.typography.titleLarge.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = amountColor,
                    maxLines = 1
                )
            }

            // Account, Category, UTR chips
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val accountLabel = when {
                    draft.type == TransactionType.TRANSFER && matchedAccount != null && destinationAccount != null ->
                        "${matchedAccount.name} → ${destinationAccount.name}"
                    matchedAccount != null ->
                        if (matchedAccount.maskedNumber.isNotBlank()) "${matchedAccount.name} (•••• ${matchedAccount.maskedNumber.takeLast(4)})"
                        else matchedAccount.name
                    fallbackAccount != null -> "Default: ${fallbackAccount.name}"
                    else -> "Account Needed"
                }
                DraftPill(
                    text = accountLabel,
                    containerColor = if (matchedAccount != null) colors.surfaceContainerHigh else colors.tertiaryContainer.copy(alpha = 0.65f),
                    contentColor = if (matchedAccount != null) colors.onSurface else colors.onTertiaryContainer
                )

                if (draft.type != TransactionType.TRANSFER) {
                    val categoryLabel = suggestedCategory?.name ?: "Uncategorized"
                    DraftPill(
                        text = categoryLabel,
                        containerColor = if (suggestedCategory != null) colors.primaryContainer.copy(alpha = 0.7f) else colors.surfaceContainerHigh,
                        contentColor = if (suggestedCategory != null) colors.onPrimaryContainer else colors.onSurfaceVariant
                    )
                }

                if (!draft.utrOrRef.isNullOrBlank()) {
                    DraftPill(
                        text = "Ref: ${draft.utrOrRef}",
                        containerColor = colors.surfaceContainerHigh,
                        contentColor = colors.onSurfaceVariant
                    )
                }
            }

            // Collapsible Original Notification preview
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        haptics.selection()
                        previewExpanded = !previewExpanded
                    },
                shape = RoundedCornerShape(14.dp),
                color = colors.surfaceContainer
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Original Notification",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant
                        )
                        Icon(
                            imageVector = if (previewExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    AnimatedVisibility(visible = previewExpanded) {
                        Column(
                            modifier = Modifier.padding(top = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (draft.rawTitle.isNotBlank()) {
                                Text(
                                    text = draft.rawTitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface
                                )
                            }
                            Text(
                                text = draft.rawText,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 1-Tap Action Row: Approve | Edit | Dismiss
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val approveInt = remember { MutableInteractionSource() }
                val editInt = remember { MutableInteractionSource() }
                val dismissInt = remember { MutableInteractionSource() }

                Button(
                    onClick = onApprove,
                    shapes = ButtonDefaults.shapes(),
                    interactionSource = approveInt,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1.2f)
                        .pressScale(approveInt, SpendTrackMotion.ScaleButton)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Approve", maxLines = 1)
                }

                FilledTonalButton(
                    onClick = onEdit,
                    shapes = ButtonDefaults.shapes(),
                    interactionSource = editInt,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .pressScale(editInt, SpendTrackMotion.ScaleButton)
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Edit", maxLines = 1)
                }

                OutlinedButton(
                    onClick = onDismiss,
                    shapes = ButtonDefaults.shapes(),
                    interactionSource = dismissInt,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.pressScale(dismissInt, SpendTrackMotion.ScaleButton)
                ) {
                    Text("Dismiss", maxLines = 1)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun IgnoreSimilarAlertsDialog(
    draft: PendingTransactionEntity,
    onDismiss: () -> Unit,
    onConfirm: (String, Boolean) -> Unit
) {
    var keyword by remember(draft.id) { mutableStateOf(draft.merchantName) }
    var onlyThisApp by remember(draft.id) { mutableStateOf(true) }
    val appName = AllowlistedApps.displayName(draft.sourcePackage)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Ignore Similar Alerts", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Future alerts matching this rule will be ignored automatically and will not create drafts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Merchant or Keyword") },
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onlyThisApp = !onlyThisApp }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Only from $appName",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = onlyThisApp, onCheckedChange = { onlyThisApp = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(keyword.trim(), onlyThisApp) },
                enabled = keyword.trim().isNotBlank() || onlyThisApp,
                shapes = ButtonDefaults.shapes()
            ) {
                Text("Mute & Dismiss")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NotificationAutoDraftSettingsScreen(
    pendingDraftCount: Int,
    mutedRules: List<MutedSenderRuleEntity>,
    merchantRules: List<MerchantRuleEntity>,
    categories: List<CategoryEntity>,
    onBack: () -> Unit,
    onOpenDrafts: () -> Unit,
    onOpenTestParser: () -> Unit,
    onDeleteMutedRule: (MutedSenderRuleEntity) -> Unit,
    onDeleteMerchantRule: (MerchantRuleEntity) -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val lifecycleOwner = LocalLifecycleOwner.current

    var autoDraftEnabled by remember { mutableStateOf(NotificationAutoDraftPreferences.isAutoDraftEnabled(context)) }
    var quickActionsEnabled by remember { mutableStateOf(NotificationAutoDraftPreferences.isQuickActionNotificationsEnabled(context)) }
    var hasNotificationAccess by remember { mutableStateOf(NotificationAutoDraftPreferences.isNotificationAccessGranted(context)) }
    var ignoringBatteryOpt by remember { mutableStateOf(NotificationAutoDraftPreferences.isIgnoringBatteryOptimizations(context)) }
    var hasPostNotifPermission by remember { mutableStateOf(checkPostNotificationsPermission(context)) }
    var showAllSupportedApps by remember { mutableStateOf(false) }

    var appList by remember { mutableStateOf(AllowlistedApps.queryAppsWithInstallStatus(context)) }

    // Refresh OS permission & battery optimization state whenever returning from Android settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationAccess = NotificationAutoDraftPreferences.isNotificationAccessGranted(context)
                ignoringBatteryOpt = NotificationAutoDraftPreferences.isIgnoringBatteryOptimizations(context)
                hasPostNotifPermission = checkPostNotificationsPermission(context)
                appList = AllowlistedApps.queryAppsWithInstallStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val displayedApps = remember(appList, showAllSupportedApps) {
        if (showAllSupportedApps) appList
        else appList.filter { it.isInstalled || it.isCustom }
    }
    val categoryMap = remember(categories) { categories.associateBy { it.id } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Notification Auto-Draft",
                subtitle = "100% offline alert parsing & drafting",
                onBack = onBack,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }

        // Capture Status Section
        item { AutoDraftSectionHeader("Capture Status") }
        item {
            AutoDraftGroupCard {
                AutoDraftSettingsRow(
                    title = "Enable Auto-Draft",
                    sub = if (autoDraftEnabled) "Listening for allowlisted SMS, UPI, and bank alerts" else "Paused — incoming alerts are ignored",
                    icon = Icons.Outlined.AutoAwesome,
                    iconContainerColor = colors.primaryContainer,
                    iconTintColor = colors.onPrimaryContainer,
                    shape = autoDraftSegmentShape(0, 2),
                    trailing = {
                        Switch(
                            checked = autoDraftEnabled,
                            onCheckedChange = { enabled ->
                                haptics.selection()
                                autoDraftEnabled = enabled
                                NotificationAutoDraftPreferences.setAutoDraftEnabled(context, enabled)
                            },
                            thumbContent = {
                                Icon(
                                    imageVector = if (autoDraftEnabled) Icons.Default.Check else Icons.Default.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(SwitchDefaults.IconSize)
                                )
                            }
                        )
                    },
                    onClick = {
                        haptics.selection()
                        autoDraftEnabled = !autoDraftEnabled
                        NotificationAutoDraftPreferences.setAutoDraftEnabled(context, autoDraftEnabled)
                    }
                )
                AutoDraftSettingsRow(
                    title = "Notification Access",
                    sub = if (hasNotificationAccess) {
                        "Granted — SpendWise can read allowlisted alerts locally"
                    } else {
                        "Tap to grant Notification Access in Android Settings"
                    },
                    icon = Icons.Outlined.AdminPanelSettings,
                    iconContainerColor = if (hasNotificationAccess) colors.primaryContainer else colors.errorContainer,
                    iconTintColor = if (hasNotificationAccess) colors.onPrimaryContainer else colors.onErrorContainer,
                    shape = autoDraftSegmentShape(1, 2),
                    trailing = {
                        DraftPill(
                            text = if (hasNotificationAccess) "Granted" else "Not Granted",
                            containerColor = if (hasNotificationAccess) colors.primaryContainer else colors.errorContainer,
                            contentColor = if (hasNotificationAccess) colors.onPrimaryContainer else colors.onErrorContainer
                        )
                    },
                    onClick = {
                        haptics.click()
                        openNotificationListenerSettings(context)
                    }
                )
            }
        }

        // Quick Actions and Tools
        item { AutoDraftSectionHeader("Quick Actions and Tools") }
        item {
            AutoDraftGroupCard {
                AutoDraftSettingsRow(
                    title = "Quick Action Notifications",
                    sub = when {
                        !autoDraftEnabled -> "Enable Auto-Draft above to post shade actions"
                        !hasPostNotifPermission -> "Notification permission needed in Android Settings"
                        quickActionsEnabled -> "Quiet Transaction Drafts alerts with Save, Edit & Dismiss"
                        else -> "Disabled — review drafts directly inside SpendWise"
                    },
                    icon = Icons.Outlined.NotificationsActive,
                    iconContainerColor = colors.secondaryContainer,
                    iconTintColor = colors.onSecondaryContainer,
                    shape = autoDraftSegmentShape(0, 3),
                    trailing = {
                        Switch(
                            checked = quickActionsEnabled,
                            enabled = autoDraftEnabled,
                            onCheckedChange = { enabled ->
                                haptics.selection()
                                quickActionsEnabled = enabled
                                NotificationAutoDraftPreferences.setQuickActionNotificationsEnabled(context, enabled)
                            },
                            thumbContent = {
                                Icon(
                                    imageVector = if (quickActionsEnabled) Icons.Default.Check else Icons.Default.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(SwitchDefaults.IconSize)
                                )
                            }
                        )
                    },
                    onClick = {
                        if (autoDraftEnabled) {
                            haptics.selection()
                            quickActionsEnabled = !quickActionsEnabled
                            NotificationAutoDraftPreferences.setQuickActionNotificationsEnabled(context, quickActionsEnabled)
                        }
                    }
                )
                AutoDraftSettingsRow(
                    title = "Transaction Drafts Inbox",
                    sub = if (pendingDraftCount > 0) "$pendingDraftCount drafts awaiting review" else "Review, approve, or edit captured drafts",
                    icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                    iconContainerColor = colors.tertiaryContainer,
                    iconTintColor = colors.onTertiaryContainer,
                    shape = autoDraftSegmentShape(1, 3),
                    trailing = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (pendingDraftCount > 0) {
                                DraftPill(
                                    text = "$pendingDraftCount",
                                    containerColor = colors.primaryContainer,
                                    contentColor = colors.onPrimaryContainer
                                )
                            }
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.onSurfaceVariant)
                        }
                    },
                    onClick = {
                        haptics.click()
                        onOpenDrafts()
                    }
                )
                AutoDraftSettingsRow(
                    title = "Test Parser Sandbox",
                    sub = "Paste sample SMS or UPI alerts without saving to your ledger",
                    icon = Icons.Outlined.Science,
                    iconContainerColor = colors.surfaceContainerHigh,
                    iconTintColor = colors.primary,
                    shape = autoDraftSegmentShape(2, 3),
                    trailing = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.onSurfaceVariant)
                    },
                    onClick = {
                        haptics.click()
                        onOpenTestParser()
                    }
                )
            }
        }

        // Background Reliability Card
        item { AutoDraftSectionHeader("Background Reliability") }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            ExpressiveTonalIconBadge(
                                icon = Icons.Outlined.BatteryChargingFull,
                                contentDescription = null,
                                containerColor = if (ignoringBatteryOpt) colors.primaryContainer else colors.tertiaryContainer,
                                contentColor = if (ignoringBatteryOpt) colors.onPrimaryContainer else colors.onTertiaryContainer,
                                polygon = MaterialShapes.Cookie9Sided,
                                size = 40.dp,
                                iconSize = 20.dp
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Battery & Autostart",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface
                                )
                                Text(
                                    text = if (ignoringBatteryOpt) {
                                        "Battery optimization is disabled for SpendWise"
                                    } else {
                                        "Set battery mode to Unrestricted so Android does not stop the listener"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        DraftPill(
                            text = if (ignoringBatteryOpt) "Unrestricted" else "Battery Optimized",
                            containerColor = if (ignoringBatteryOpt) colors.primaryContainer else colors.errorContainer,
                            contentColor = if (ignoringBatteryOpt) colors.onPrimaryContainer else colors.onErrorContainer
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceContainer
                    ) {
                        Text(
                            text = "Tip for HyperOS / MIUI / ColorOS: Open App Info → Battery → select Unrestricted, and enable Autostart so background capture stays reliable.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val batteryInt = remember { MutableInteractionSource() }
                        Button(
                            onClick = {
                                haptics.click()
                                openAppBatterySettings(context)
                            },
                            shapes = ButtonDefaults.shapes(),
                            interactionSource = batteryInt,
                            modifier = Modifier
                                .weight(1f)
                                .pressScale(batteryInt, SpendTrackMotion.ScaleButton)
                        ) {
                            Text(if (ignoringBatteryOpt) "App Battery Info" else "Set Unrestricted")
                        }
                        if (!ignoringBatteryOpt) {
                            val optListInt = remember { MutableInteractionSource() }
                            FilledTonalButton(
                                onClick = {
                                    haptics.click()
                                    openBatteryOptimizationList(context)
                                },
                                shapes = ButtonDefaults.shapes(),
                                interactionSource = optListInt,
                                modifier = Modifier.pressScale(optListInt, SpendTrackMotion.ScaleButton)
                            ) {
                                Text("Battery List")
                            }
                        }
                    }
                }
            }
        }

        // Allowed Apps
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AutoDraftSectionHeader("Allowed Apps", topPadding = 0.dp)
                TextButton(
                    onClick = {
                        haptics.selection()
                        showAllSupportedApps = !showAllSupportedApps
                    },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(if (showAllSupportedApps) "Installed Only" else "Show All (${appList.size})")
                }
            }
        }

        if (displayedApps.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "No Allowlisted Apps Detected",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface
                        )
                        Text(
                            text = "Only installed SMS, UPI, and Indian banking apps are shown here. Tap Show All above to inspect or pre-configure all supported packages.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            item {
                AutoDraftGroupCard {
                    displayedApps.forEachIndexed { index, item ->
                        AutoDraftSettingsRow(
                            title = item.spec.displayName,
                            sub = buildString {
                                append(item.spec.category.label)
                                if (item.isCustom) append(" · Custom allowlisted")
                                else if (!item.isInstalled) append(" · Not installed")
                            },
                            icon = when (item.spec.category) {
                                AppCategory.SMS -> Icons.Outlined.Sms
                                AppCategory.UPI -> Icons.Outlined.QrCode2
                                AppCategory.BANK -> Icons.Outlined.AccountBalance
                            },
                            iconContainerColor = colors.surfaceContainerHigh,
                            iconTintColor = colors.primary,
                            shape = autoDraftSegmentShape(index, displayedApps.size),
                            trailing = {
                                Switch(
                                    checked = item.isEnabled,
                                    onCheckedChange = { enabled ->
                                        haptics.selection()
                                        NotificationAutoDraftPreferences.setPackageEnabled(
                                            context,
                                            item.spec.packageName,
                                            enabled
                                        )
                                        appList = AllowlistedApps.queryAppsWithInstallStatus(context)
                                    }
                                )
                            },
                            onClick = {
                                haptics.selection()
                                val next = !item.isEnabled
                                NotificationAutoDraftPreferences.setPackageEnabled(
                                    context,
                                    item.spec.packageName,
                                    next
                                )
                                appList = AllowlistedApps.queryAppsWithInstallStatus(context)
                            }
                        )
                    }
                }
            }
        }

        // Muted Senders
        item { AutoDraftSectionHeader("Muted Senders") }
        if (mutedRules.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow)
                ) {
                    Text(
                        text = "No muted alerts yet. When dismissing a noisy draft, choose Ignore Similar Alerts to mute it here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            item {
                AutoDraftGroupCard {
                    mutedRules.forEachIndexed { index, rule ->
                        val title = rule.keyword.ifBlank { AllowlistedApps.displayName(rule.sourcePackage) }
                        val sub = if (rule.sourcePackage != null) {
                            "App: ${AllowlistedApps.displayName(rule.sourcePackage)}"
                        } else {
                            "All allowlisted apps"
                        }
                        AutoDraftSettingsRow(
                            title = title,
                            sub = sub,
                            icon = Icons.Outlined.NotificationsOff,
                            iconContainerColor = colors.errorContainer.copy(alpha = 0.7f),
                            iconTintColor = colors.onErrorContainer,
                            shape = autoDraftSegmentShape(index, mutedRules.size),
                            trailing = {
                                FilledTonalButton(
                                    onClick = {
                                        haptics.confirm()
                                        onDeleteMutedRule(rule)
                                    },
                                    shapes = ButtonDefaults.shapes(),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text("Unmute", style = MaterialTheme.typography.labelMedium)
                                }
                            },
                            onClick = {
                                haptics.confirm()
                                onDeleteMutedRule(rule)
                            }
                        )
                    }
                }
            }
        }

        // Learned Merchant Rules
        if (merchantRules.isNotEmpty()) {
            item { AutoDraftSectionHeader("Learned Merchant Rules") }
            item {
                AutoDraftGroupCard {
                    merchantRules.forEachIndexed { index, rule ->
                        val catName = if (rule.defaultType == TransactionType.TRANSFER) {
                            "Transfer"
                        } else {
                            categoryMap[rule.categoryId]?.name ?: "Uncategorized"
                        }
                        AutoDraftSettingsRow(
                            title = OfflineTransactionParser.toTitleCase(rule.normalizedMerchant),
                            sub = "$catName · ${rule.matchCount} ${if (rule.matchCount == 1) "match" else "matches"}",
                            icon = Icons.Outlined.BookmarkAdded,
                            iconContainerColor = colors.primaryContainer.copy(alpha = 0.75f),
                            iconTintColor = colors.onPrimaryContainer,
                            shape = autoDraftSegmentShape(index, merchantRules.size),
                            trailing = {
                                IconButton(
                                    onClick = {
                                        haptics.selection()
                                        onDeleteMerchantRule(rule)
                                    }
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "Delete learned rule",
                                        tint = colors.onSurfaceVariant
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TestParserSandboxScreen(
    recentListenerEvents: List<ListenerEventLogEntity> = emptyList(),
    onRefreshListenerEvents: suspend () -> List<ListenerEventLogEntity> = { recentListenerEvents },
    onClearListenerEvents: () -> Unit = {},
    onBack: () -> Unit,
    onEvaluate: suspend (CapturedNotificationInput, Boolean, Boolean, Set<String>) -> SandboxTestResult,
) {
    val context = LocalContext.current
    val haptics = rememberSpendTrackHaptics()
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    data class SourceAppChoice(val label: String, val packageName: String, val checkAllowlist: Boolean)

    var customAllowlistedPackages by remember {
        mutableStateOf(NotificationAutoDraftPreferences.getCustomAllowlistedPackages(context))
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                customAllowlistedPackages = NotificationAutoDraftPreferences.getCustomAllowlistedPackages(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val appChoices = remember(customAllowlistedPackages) {
        val builtInPackages = AllowlistedApps.allowlistedPackages
        val customChoices = customAllowlistedPackages
            .filter { it !in builtInPackages }
            .sorted()
            .map { pkg -> SourceAppChoice("$pkg (Custom Allowlisted)", pkg, true) }
        listOf(SourceAppChoice("Any Allowlisted App (Google Messages)", "com.google.android.apps.messaging", true)) +
            AllowlistedApps.allSpecs.map { SourceAppChoice("${it.displayName} (${it.category.label})", it.packageName, true) } +
            customChoices +
            listOf(SourceAppChoice("WhatsApp (Non-Allowlisted Test)", "com.whatsapp", true))
    }

    var selectedChoiceIndex by remember { mutableIntStateOf(0) }
    var appMenuExpanded by remember { mutableStateOf(false) }
    var sampleTitle by remember { mutableStateOf("") }
    var sampleText by remember { mutableStateOf("") }
    var testResult by remember { mutableStateOf<SandboxTestResult?>(null) }
    var eventsExpanded by remember { mutableStateOf(false) }
    var refreshedEvents by remember { mutableStateOf<List<ListenerEventLogEntity>?>(null) }

    LaunchedEffect(recentListenerEvents) {
        refreshedEvents = null
    }
    val displayedEvents = refreshedEvents ?: recentListenerEvents

    val samples = remember {
        listOf(
            "Slice Income" to Triple("indwin.c3.shareapp", "UPI payment received!", "You’ve got ₹1 from TUSHAR NITENDRA BISEN in your slice bank a/c xx7164. Avl. Bal. ₹333.45"),
            "Slice SFB" to Triple("indwin.c3.shareapp", "Slice SFB", "Rs.250.00 debited from Slice SFB A/c XX7164 on 20-11-26 to SWIGGY INDIA. UPI Ref 612345678901. Avl Bal Rs.15,400.00"),
            "HDFC Card" to Triple("com.google.android.apps.messaging", "AD-HDFCBK", "Alert: INR 1,299.00 spent on HDFC Bank Credit Card XX9642 at AMAZON PAY INDIA on 20-11-26. Avl Lmt INR 88,701.00"),
            "GPay" to Triple("com.google.android.apps.nbu.paisa.user", "Swiggy", "Paid ₹340.00 to Zomato via UPI. Ref: 612345678902"),
            "Self Transfer" to Triple("com.google.android.apps.messaging", "HDFC Bank", "Paid ₹15,000.00 from HDFC XX7164 towards HDFC Credit Card XX9642 bill payment. Ref 699887766554"),
            "OTP Noise" to Triple("com.google.android.apps.messaging", "AD-HDFCBK", "482910 is your OTP for transaction of Rs. 2,500.00 at Flipkart. Do not share this OTP."),
            "Promo Noise" to Triple("com.dreamplug.androidapp", "CRED", "Win up to ₹1,000 cashback offer! Pay your bill now.")
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Surface(
                color = colors.background,
                tonalElevation = 0.dp
            ) {
                ExpressiveScreenHeader(
                    title = "Test Parser Sandbox",
                    subtitle = "Test extraction offline without touching your ledger",
                    subtitleMaxLines = 2,
                    onBack = onBack,
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.statusBars
                                .union(WindowInsets.displayCutout)
                                .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                        )
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                )
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Quick sample presets
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    samples.forEach { (chipLabel, payload) ->
                        AssistChip(
                            onClick = {
                                haptics.selection()
                                val idx = appChoices.indexOfFirst { it.packageName == payload.first }.coerceAtLeast(0)
                                selectedChoiceIndex = idx
                                sampleTitle = payload.second
                                sampleText = payload.third
                                testResult = null
                            },
                            label = { Text(chipLabel) }
                        )
                    }
                }
            }

            item {
                val safeIndex = selectedChoiceIndex.coerceIn(0, appChoices.lastIndex)
                val selectedChoice = appChoices[safeIndex]
                Box(Modifier.fillMaxWidth()) {
                    ExpressiveSelectionField(
                        label = "Source App (Optional)",
                        value = selectedChoice.label,
                        expanded = appMenuExpanded,
                        onClick = { appMenuExpanded = true }
                    )
                    DropdownMenu(
                        expanded = appMenuExpanded,
                        onDismissRequest = { appMenuExpanded = false }
                    ) {
                        appChoices.forEachIndexed { index, choice ->
                            DropdownMenuItem(
                                text = { Text(choice.label) },
                                onClick = {
                                    haptics.selection()
                                    selectedChoiceIndex = index
                                    appMenuExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = sampleTitle,
                    onValueChange = { sampleTitle = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Notification Title (Optional)") },
                    placeholder = { Text("e.g. AD-HDFCBK or Google Pay") },
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true
                )
            }

            item {
                OutlinedTextField(
                    value = sampleText,
                    onValueChange = { sampleText = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp),
                    label = { Text("Bank SMS or UPI Notification Text") },
                    placeholder = { Text("Paste sample alert text here...") },
                    shape = MaterialTheme.shapes.medium,
                    maxLines = 6
                )
            }

            item {
                val testInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = {
                        haptics.click()
                        val safeIndex = selectedChoiceIndex.coerceIn(0, appChoices.lastIndex)
                        val choice = appChoices[safeIndex]
                        val customSet = NotificationAutoDraftPreferences.getCustomAllowlistedPackages(context)
                        val pkgEnabled = if (AllowlistedApps.isAllowlisted(choice.packageName, customSet)) {
                            NotificationAutoDraftPreferences.isPackageEnabled(context, choice.packageName)
                        } else true
                        val input = CapturedNotificationInput(
                            sourcePackage = choice.packageName,
                            postedAt = System.currentTimeMillis(),
                            title = sampleTitle,
                            text = sampleText,
                            bigText = sampleText
                        )
                        scope.launch {
                            testResult = onEvaluate(input, choice.checkAllowlist, pkgEnabled, customSet)
                        }
                    },
                    enabled = sampleText.isNotBlank() || sampleTitle.isNotBlank(),
                    shapes = ButtonDefaults.shapes(),
                    interactionSource = testInteraction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .pressScale(testInteraction)
                ) {
                    Text("Test Extraction")
                }
            }

            testResult?.let { res ->
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(),
                        shape = MaterialTheme.shapes.extraLarge,
                        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (res.isParsed) colors.primary.copy(alpha = 0.35f) else colors.error.copy(alpha = 0.35f)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Parsed Output",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface
                                )
                                DraftPill(
                                    text = if (res.isParsed) "Parsed" else "Ignored",
                                    containerColor = if (res.isParsed) colors.primaryContainer else colors.errorContainer,
                                    contentColor = if (res.isParsed) colors.onPrimaryContainer else colors.onErrorContainer
                                )
                            }

                            if (!res.isParsed) {
                                Text(
                                    text = res.rejectionReason?.label ?: "Ignored",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.error,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (res.rejectionDetail.isNotBlank()) {
                                    Text(
                                        text = res.rejectionDetail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                            } else {
                                SandboxOutputRow(
                                    label = "Amount",
                                    value = res.amountPaise?.let(::formatIndianMoney)
                                        ?: res.amountBigDecimal?.toPlainString().orEmpty()
                                )
                                SandboxOutputRow(
                                    label = "Type",
                                    value = when (res.type) {
                                        TransactionType.EXPENSE -> "Expense"
                                        TransactionType.INCOME -> "Income"
                                        TransactionType.TRANSFER -> "Transfer"
                                        null -> "Unknown"
                                    }
                                )
                                SandboxOutputRow(
                                    label = "Cleaned Merchant",
                                    value = res.cleanedMerchant.orEmpty().ifBlank { "—" }
                                )
                                SandboxOutputRow(
                                    label = "Matched Account",
                                    value = res.matchedAccount?.let { acc ->
                                        if (acc.maskedNumber.isNotBlank()) "${acc.name} (•••• ${acc.maskedNumber.takeLast(4)})"
                                        else acc.name
                                    } ?: "No matching account"
                                )
                                if (res.type == TransactionType.TRANSFER && res.destinationAccount != null) {
                                    SandboxOutputRow(
                                        label = "Destination Account",
                                        value = res.destinationAccount.name
                                    )
                                }
                                SandboxOutputRow(
                                    label = "Suggested Category",
                                    value = when {
                                        res.type == TransactionType.TRANSFER -> "Not applicable (Transfer)"
                                        res.suggestedCategory != null -> "${res.suggestedCategory.name} (${res.categoryMatchSource.label})"
                                        else -> "Uncategorized"
                                    }
                                )
                                SandboxOutputRow(
                                    label = "UTR / Ref",
                                    value = res.utrOrRef ?: "None"
                                )
                            }

                            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.25f))
                            Text(
                                text = "Sandbox preview only — no drafts or ledger entries were saved.",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Collapsible Recent Listener Events Debug Log
            item {
                RecentListenerEventsCard(
                    events = displayedEvents,
                    expanded = eventsExpanded,
                    customAllowlistedPackages = customAllowlistedPackages,
                    onToggleExpand = {
                        haptics.selection()
                        eventsExpanded = !eventsExpanded
                    },
                    onRefresh = {
                        haptics.click()
                        scope.launch {
                            refreshedEvents = onRefreshListenerEvents()
                        }
                    },
                    onClear = {
                        haptics.selection()
                        refreshedEvents = emptyList()
                        onClearListenerEvents()
                    },
                    onAddPackageToAllowlist = { pkg ->
                        haptics.confirm()
                        NotificationAutoDraftPreferences.addCustomAllowlistedPackage(context, pkg)
                        customAllowlistedPackages = NotificationAutoDraftPreferences.getCustomAllowlistedPackages(context)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RecentListenerEventsCard(
    events: List<ListenerEventLogEntity>,
    expanded: Boolean,
    customAllowlistedPackages: Set<String>,
    onToggleExpand: () -> Unit,
    onRefresh: () -> Unit,
    onClear: () -> Unit,
    onAddPackageToAllowlist: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onToggleExpand)
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ExpressiveTonalIconBadge(
                        icon = Icons.Outlined.History,
                        contentDescription = null,
                        containerColor = colors.surfaceContainerHigh,
                        contentColor = colors.primary,
                        polygon = MaterialShapes.Cookie9Sided,
                        size = 38.dp,
                        iconSize = 19.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Recent Listener Events",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface
                        )
                        Text(
                            text = if (events.isEmpty()) {
                                "No live notifications logged yet"
                            } else {
                                "${events.size} recent ${if (events.size == 1) "event" else "events"} (last 20)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (expanded) "Collapse events" else "Expand events",
                    tint = colors.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onRefresh,
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Refresh", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onClear,
                            enabled = events.isNotEmpty(),
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Clear", maxLines = 1)
                        }
                    }

                    if (events.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surfaceContainer
                        ) {
                            Text(
                                text = "When notifications arrive while Notification Access is granted, their timestamp, package name, and exact capture or skip outcome appear here locally (no message contents are logged).",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            events.forEach { event ->
                                ListenerEventRow(
                                    event = event,
                                    isNowAllowlisted = AllowlistedApps.isAllowlisted(event.packageName, customAllowlistedPackages),
                                    onAddToAllowlist = { onAddPackageToAllowlist(event.packageName) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ListenerEventRow(
    event: ListenerEventLogEntity,
    isNowAllowlisted: Boolean,
    onAddToAllowlist: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val isSavedOrMerged = event.outcomeReason == ListenerOutcomeReasons.SAVED_DRAFT ||
        event.outcomeReason == ListenerOutcomeReasons.MERGED_DRAFT
    val isNeutralSkip = event.outcomeReason == ListenerOutcomeReasons.SKIPPED_DUPLICATE ||
        event.outcomeReason == ListenerOutcomeReasons.SKIPPED_ONGOING
    val pillContainer = when {
        isSavedOrMerged -> colors.primaryContainer
        isNeutralSkip -> colors.surfaceContainerHigh
        else -> colors.errorContainer
    }
    val pillContent = when {
        isSavedOrMerged -> colors.onPrimaryContainer
        isNeutralSkip -> colors.onSurfaceVariant
        else -> colors.onErrorContainer
    }
    val friendlyName = AllowlistedApps.specFor(event.packageName)?.displayName

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    if (friendlyName != null) {
                        Text(
                            text = friendlyName,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = event.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (friendlyName == null) colors.onSurface else colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = formatListenerEventTimestamp(event.timestamp),
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = colors.onSurfaceVariant,
                    maxLines = 1
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    DraftPill(
                        text = event.outcomeReason,
                        containerColor = pillContainer,
                        contentColor = pillContent
                    )
                }

                if (event.outcomeReason == ListenerOutcomeReasons.SKIPPED_NOT_ALLOWLISTED) {
                    Spacer(Modifier.width(8.dp))
                    if (isNowAllowlisted) {
                        DraftPill(
                            text = "Allowlisted",
                            containerColor = colors.primaryContainer,
                            contentColor = colors.onPrimaryContainer
                        )
                    } else {
                        FilledTonalButton(
                            onClick = onAddToAllowlist,
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Allowlist",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SandboxOutputRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.tabular(),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DraftPill(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = CircleShape,
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold).tabular(),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun AutoDraftSectionHeader(
    text: String,
    topPadding: androidx.compose.ui.unit.Dp = 12.dp
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = topPadding, bottom = 4.dp)
    )
}

@Composable
private fun AutoDraftGroupCard(
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            content = content
        )
    }
}

@Composable
private fun AutoDraftSettingsRow(
    title: String,
    sub: String = "",
    icon: ImageVector,
    iconContainerColor: Color,
    iconTintColor: Color,
    shape: RoundedCornerShape,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val rowMod = if (onClick != null) {
        Modifier
            .fillMaxWidth()
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleRow)
            .clip(shape)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    } else {
        Modifier
            .fillMaxWidth()
            .clip(shape)
    }
    Surface(
        modifier = rowMod,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(iconContainerColor, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTintColor,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            trailing?.invoke()
        }
    }
}

private fun autoDraftSegmentShape(index: Int, count: Int): RoundedCornerShape = when {
    count <= 1 -> RoundedCornerShape(24.dp)
    index == 0 -> RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
    index == count - 1 -> RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 24.dp, bottomEnd = 24.dp)
    else -> RoundedCornerShape(6.dp)
}

private fun formatDraftTimestamp(epochMs: Long): String = runCatching {
    val dt = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
    dt.format(DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH))
}.getOrDefault("")

private fun formatListenerEventTimestamp(epochMs: Long): String = runCatching {
    val dt = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
    dt.format(DateTimeFormatter.ofPattern("d MMM, h:mm:ss a", Locale.ENGLISH))
}.getOrDefault("")

private fun checkPostNotificationsPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    } else true
}

private fun openNotificationListenerSettings(context: Context) {
    val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }.onFailure {
        openAppBatterySettings(context)
    }
}

private fun openAppBatterySettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

private fun openBatteryOptimizationList(context: Context) {
    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }.onFailure {
        openAppBatterySettings(context)
    }
}
