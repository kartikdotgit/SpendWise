package com.spendtrack.app.ui.notifications

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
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
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.spendtrack.app.data.local.*
import com.spendtrack.app.notifications.*
import com.spendtrack.app.notifications.island.*
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.*
import com.spendtrack.app.domain.EligibleSettlementPerson
import com.spendtrack.app.domain.SettlementTransactionMatcher
import com.spendtrack.app.domain.formatIndianMoney
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current) {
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
internal fun draftRequiresEditorBeforeApproval(
    draft: PendingTransactionEntity,
    accounts: List<AccountEntity>,
): Boolean {
    val accountMap = accounts.associateBy { it.id }
    return when (draft.type) {
        TransactionType.TRANSFER -> {
            val fromAcc = draft.matchedAccountId?.let { accountMap[it] }
            val toAcc = draft.destinationAccountId?.let { accountMap[it] }
            fromAcc == null ||
                toAcc == null ||
                fromAcc.id == toAcc.id ||
                !SliceAccountPolicy.canReceiveTransaction(
                    target = toAcc,
                    type = TransactionType.TRANSFER,
                    sourceAccount = fromAcc,
                )
        }
        else -> {
            val targetAcc = draft.matchedAccountId?.let { accountMap[it] }
            targetAcc != null && !SliceAccountPolicy.canReceiveTransaction(
                target = targetAcc,
                type = draft.type,
                isSystemInterest = false,
            )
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
    onApprove: (Long, Long?) -> Unit,
    onEdit: (PendingTransactionEntity, Long?) -> Unit,
    onDismiss: (Long) -> Unit,
    onIgnoreSimilar: (Long, String, String?) -> Unit,
    people: List<PersonEntity> = emptyList(),
    owed: List<OwedEntity> = emptyList(),
    bottomContentPadding: Dp = 0.dp,
    applySystemBarPadding: Boolean = true,
    showBackButton: Boolean = true,
) {
    val haptics = rememberSpendTrackHaptics()
    val accountMap = remember(accounts) { accounts.associateBy { it.id } }
    val categoryMap = remember(categories) { categories.associateBy { it.id } }
    val fallbackAccount = remember(accounts, defaultAccountId) {
        defaultAccountId?.let { id -> accounts.firstOrNull { it.id == id && !it.isSliceAtom } }
            ?: accounts.firstOrNull { !it.isCreditCard && !it.isSliceAtom }
            ?: accounts.firstOrNull { !it.isSliceAtom }
    }
    var muteTargetDraft by remember { mutableStateOf<PendingTransactionEntity?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (applySystemBarPadding) Modifier.statusBarsPadding().navigationBarsPadding()
                else Modifier
            )
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding + 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Transaction Drafts",
                subtitle = if (drafts.isEmpty()) "All caught up" else "${drafts.size} awaiting review",
                onBack = if (showBackButton) onBack else null,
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
                    message = "Captured bank SMS, UPI, and email alerts appear here as drafts until you approve or dismiss them.",
                    icon = Icons.Outlined.NotificationsNone,
                    actionLabel = "Auto-Draft Settings",
                    onAction = onOpenSettings
                )
            }
        } else {
            items(drafts, key = { it.id }) { draft ->
                val strongMatch = remember(draft.id, draft.type, draft.amountPaise, draft.merchantName, people, owed) {
                    if (draft.type == TransactionType.TRANSFER) null
                    else SettlementTransactionMatcher.findStrongPersonMatch(
                        transactionType = draft.type,
                        amountPaise = draft.amountPaise,
                        description = draft.merchantName,
                        people = people,
                        owedEntries = owed
                    )
                }
                TransactionDraftCard(
                    draft = draft,
                    matchedAccount = draft.matchedAccountId?.let { accountMap[it] },
                    destinationAccount = draft.destinationAccountId?.let { accountMap[it] },
                    fallbackAccount = fallbackAccount,
                    suggestedCategory = draft.suggestedCategoryId?.let { categoryMap[it] },
                    strongSettlementMatch = strongMatch,
                    onApprove = { linkPersonId ->
                        haptics.confirm()
                        onApprove(draft.id, linkPersonId)
                    },
                    onEdit = { linkPersonId ->
                        haptics.click()
                        onEdit(draft, linkPersonId)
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
    strongSettlementMatch: EligibleSettlementPerson? = null,
    onApprove: (Long?) -> Unit,
    onEdit: (Long?) -> Unit,
    onDismiss: () -> Unit,
    onIgnoreSimilar: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    var previewExpanded by remember(draft.id) { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var linkToSettlement by remember(draft.id, strongSettlementMatch?.person?.id, strongSettlementMatch?.isHighConfidence) {
        mutableStateOf(strongSettlementMatch?.isHighConfidence == true)
    }
    val isTransfer = draft.type == TransactionType.TRANSFER
    val effectiveAccount = if (isTransfer) matchedAccount else (matchedAccount ?: fallbackAccount)
    val transferTargetAllowed = destinationAccount == null || matchedAccount == null ||
        SliceAccountPolicy.canReceiveTransaction(
            target = destinationAccount,
            type = TransactionType.TRANSFER,
            sourceAccount = matchedAccount,
        )
    val nonTransferTargetAllowed = effectiveAccount != null &&
        SliceAccountPolicy.canReceiveTransaction(
            target = effectiveAccount,
            type = draft.type,
            isSystemInterest = false,
        )
    val validTransferAccounts = !isTransfer ||
        (matchedAccount != null && destinationAccount != null && matchedAccount.id != destinationAccount.id && transferTargetAllowed)
    val canTapApprove = isTransfer || effectiveAccount != null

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

    val reducedMotion = rememberReducedMotionEnabled()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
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
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    DraftPill(
                        text = AllowlistedApps.mergedSourceDisplayName(
                            draft.sourcePackage,
                            draft.secondarySourcePackage
                        ),
                        containerColor = colors.surfaceContainerHigh,
                        contentColor = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f, fill = false)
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
                    isTransfer && matchedAccount != null && destinationAccount != null && matchedAccount.id != destinationAccount.id && !transferTargetAllowed ->
                        "${matchedAccount.name} → Select valid destination"
                    isTransfer && matchedAccount != null && destinationAccount != null && matchedAccount.id != destinationAccount.id ->
                        "${matchedAccount.name} → ${destinationAccount.name}"
                    isTransfer && matchedAccount != null ->
                        "${matchedAccount.name} → Select destination"
                    isTransfer && destinationAccount != null ->
                        "Select source → ${destinationAccount.name}"
                    isTransfer ->
                        "Select source → Select destination"
                    matchedAccount != null && !nonTransferTargetAllowed ->
                        "Invalid target: ${matchedAccount.name} (Select account)"
                    matchedAccount != null ->
                        if (matchedAccount.maskedNumber.isNotBlank()) "${matchedAccount.name} (•••• ${matchedAccount.maskedNumber.takeLast(4)})"
                        else matchedAccount.name
                    fallbackAccount != null -> "Default: ${fallbackAccount.name}"
                    else -> "Account Needed"
                }
                val hasResolvedAccounts = if (isTransfer) validTransferAccounts else (matchedAccount != null && nonTransferTargetAllowed)
                DraftPill(
                    text = accountLabel,
                    containerColor = if (hasResolvedAccounts) colors.surfaceContainerHigh else colors.tertiaryContainer.copy(alpha = 0.65f),
                    contentColor = if (hasResolvedAccounts) colors.onSurface else colors.onTertiaryContainer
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

                val provenanceLabel = AllowlistedApps.sourceProvenanceLabel(
                    sourceChannelsCsv = draft.sourceChannels,
                    primaryPackage = draft.sourcePackage,
                    secondaryPackage = draft.secondarySourcePackage
                )
                if (provenanceLabel.isNotBlank()) {
                    val isMultiSourceOrEmail = draft.sourceCount > 1 ||
                        provenanceLabel.contains("Email", ignoreCase = true)
                    DraftPill(
                        text = provenanceLabel,
                        containerColor = if (isMultiSourceOrEmail) {
                            colors.secondaryContainer.copy(alpha = 0.75f)
                        } else {
                            colors.surfaceContainerHigh
                        },
                        contentColor = if (isMultiSourceOrEmail) {
                            colors.onSecondaryContainer
                        } else {
                            colors.onSurfaceVariant
                        }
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
                    AnimatedVisibility(
                        visible = previewExpanded,
                        enter = SpendTrackMotion.expandEnter(reducedMotion),
                        exit = SpendTrackMotion.expandExit(reducedMotion),
                    ) {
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

            // Proactive Personal Ledger Smart-Match Banner & Toggle Chip
            if (!isTransfer && strongSettlementMatch != null) {
                val matchSummary = strongSettlementMatch.summary
                val directionHint = if (matchSummary.netDirection == OwedDirection.OWED_TO_ME) "owes you" else "you owe"
                val isOverSettled = draft.amountPaise > matchSummary.netAmountPaise
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = if (linkToSettlement) {
                        colors.primaryContainer.copy(alpha = 0.45f)
                    } else {
                        colors.secondaryContainer.copy(alpha = 0.4f)
                    }
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Matches Personal Ledger: ${matchSummary.displayName} $directionHint ${formatIndianMoney(matchSummary.netAmountPaise)}",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = if (linkToSettlement) colors.onPrimaryContainer else colors.onSecondaryContainer
                        )
                        FilterChip(
                            selected = linkToSettlement,
                            onClick = {
                                haptics.selection()
                                linkToSettlement = !linkToSettlement
                            },
                            leadingIcon = if (linkToSettlement) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else {
                                { Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            },
                            label = {
                                Text(
                                    text = "Link as Settlement on Approve",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = colors.surfaceContainerHigh,
                                labelColor = colors.onSurface,
                                selectedContainerColor = colors.primaryContainer,
                                selectedLabelColor = colors.onPrimaryContainer,
                                selectedLeadingIconColor = colors.onPrimaryContainer
                            )
                        )
                        if (linkToSettlement && isOverSettled) {
                            Text(
                                text = "Warning: ${formatIndianMoney(draft.amountPaise)} exceeds owed balance of ${formatIndianMoney(matchSummary.netAmountPaise)}",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = colors.error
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
                val selectedLinkPersonId = if (linkToSettlement && strongSettlementMatch != null) strongSettlementMatch.person.id else null

                Button(
                    onClick = { onApprove(selectedLinkPersonId) },
                    enabled = canTapApprove,
                    shapes = ButtonDefaults.shapes(),
                    interactionSource = approveInt,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1.2f)
                        .pressScale(approveInt, SpendTrackMotion.ScaleButton)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (selectedLinkPersonId != null) "Approve & Link" else "Approve", maxLines = 1)
                }

                FilledTonalButton(
                    onClick = { onEdit(selectedLinkPersonId) },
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
    var emailNotificationsEnabled by remember { mutableStateOf(NotificationAutoDraftPreferences.isEmailNotificationsEnabled(context)) }
    var emailPreviewMissingDetected by remember { mutableStateOf(NotificationAutoDraftPreferences.isEmailPreviewMissingDetected(context)) }
    var quickActionsEnabled by remember { mutableStateOf(NotificationAutoDraftPreferences.isQuickActionNotificationsEnabled(context)) }
    var selfTransferNamesInput by remember { mutableStateOf(NotificationAutoDraftPreferences.getSelfTransferNamesRaw(context)) }
    var hasNotificationAccess by remember { mutableStateOf(NotificationAutoDraftPreferences.isNotificationAccessGranted(context)) }
    var ignoringBatteryOpt by remember { mutableStateOf(NotificationAutoDraftPreferences.isIgnoringBatteryOptimizations(context)) }
    var hasPostNotifPermission by remember { mutableStateOf(checkPostNotificationsPermission(context)) }
    var islandEnabled by remember { mutableStateOf(IslandNotificationPreferences.isEnabled(context)) }
    var islandEngineMode by remember { mutableStateOf(IslandNotificationPreferences.getEngineMode(context)) }
    var islandTimeoutMs by remember { mutableLongStateOf(IslandNotificationPreferences.getInstantPillTimeoutMs(context)) }
    var urgentReminderDays by remember { mutableIntStateOf(IslandNotificationPreferences.getUrgentReminderDays(context)) }
    var importProgressEnabled by remember { mutableStateOf(IslandNotificationPreferences.isImportProgressEnabled(context)) }
    var islandStatus by remember { mutableStateOf<IslandCapabilityStatus?>(null) }
    val diagnosticFlow = remember(context) { IslandNotificationPreferences.observeLastDiagnostic(context) }
    val lastDiagnostic by diagnosticFlow.collectAsStateWithLifecycle(initialValue = null)
    var showIslandDiagnosticDetails by remember(islandEnabled, islandEngineMode) { mutableStateOf(false) }
    val testRunnerState by LiveUpdateNotificationHelper.testRunnerState.collectAsStateWithLifecycle()
    var delayTestLaunch by remember { mutableStateOf(true) }
    var showAllSupportedApps by remember { mutableStateOf(false) }
    var showAllEmailApps by remember { mutableStateOf(false) }

    val isListenerBound by SpendWiseNotificationListenerService.isListenerBound.collectAsStateWithLifecycle()
    val lastConnectedAtMs by SpendWiseNotificationListenerService.lastConnectedAtMs.collectAsStateWithLifecycle()
    var rebindRequested by remember { mutableStateOf(false) }
    var showRebindSettingsFallback by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    var appList by remember { mutableStateOf<List<InstalledAllowlistedApp>>(emptyList()) }

    LaunchedEffect(context) {
        appList = withContext(Dispatchers.IO) { AllowlistedApps.queryAppsWithInstallStatus(context) }
        islandStatus = withContext(Dispatchers.IO) { IslandCapabilities.detect(context) }
    }

    LaunchedEffect(rebindRequested, isListenerBound, hasNotificationAccess) {
        if (isListenerBound || !hasNotificationAccess) {
            rebindRequested = false
            showRebindSettingsFallback = false
        } else if (rebindRequested) {
            delay(2_000L)
            if (!SpendWiseNotificationListenerService.isListenerBound.value) {
                showRebindSettingsFallback = true
            }
        }
    }

    // Refresh OS permission & battery optimization state off Main whenever returning from Android settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationAccess = NotificationAutoDraftPreferences.isNotificationAccessGranted(context)
                ignoringBatteryOpt = NotificationAutoDraftPreferences.isIgnoringBatteryOptimizations(context)
                hasPostNotifPermission = checkPostNotificationsPermission(context)
                emailNotificationsEnabled = NotificationAutoDraftPreferences.isEmailNotificationsEnabled(context)
                emailPreviewMissingDetected = NotificationAutoDraftPreferences.isEmailPreviewMissingDetected(context)
                SpendWiseNotificationListenerService.requestRebindIfGranted(context)
                coroutineScope.launch {
                    appList = withContext(Dispatchers.IO) { AllowlistedApps.queryAppsWithInstallStatus(context) }
                    islandStatus = withContext(Dispatchers.IO) { IslandCapabilities.detect(context) }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val emailApps = remember(appList) {
        appList.filter { it.spec.category == AppCategory.EMAIL }
    }
    val displayedEmailApps = remember(emailApps, showAllEmailApps) {
        if (showAllEmailApps) emailApps
        else emailApps.filter { it.isInstalled || it.isCustom }
    }
    val nonEmailApps = remember(appList) {
        appList.filter { it.spec.category != AppCategory.EMAIL }
    }
    val displayedApps = remember(nonEmailApps, showAllSupportedApps) {
        if (showAllSupportedApps) nonEmailApps
        else nonEmailApps.filter { it.isInstalled || it.isCustom }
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
        item { ExpressiveSettingsSectionHeader("Capture Status", Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)) }
        item {
            ExpressiveSettingsGroupCard {
                ExpressiveSettingsRow(
                    title = "Enable Auto-Draft",
                    sub = if (autoDraftEnabled) "Listening for allowlisted SMS, UPI, and bank alerts" else "Paused — incoming alerts are ignored",
                    icon = Icons.Outlined.AutoAwesome,
                    iconContainerColor = colors.primaryContainer,
                    iconTintColor = colors.onPrimaryContainer,
                    shape = expressiveSegmentShape(0, 2),
                    iconBoxSize = 40.dp,
                    iconSize = 21.dp,
                    horizontalSpacing = 14.dp,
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
                val isDarkTheme = colors.surface.luminance() < 0.5f
                val listenerBoundBg = if (isDarkTheme) Color(0xFF133822) else Color(0xFFDDF5E4)
                val listenerBoundFg = if (isDarkTheme) Color(0xFF9DF0B3) else Color(0xFF0E5326)
                val listenerWarnBg = if (isDarkTheme) Color(0xFF4A2E00) else Color(0xFFFEF3C7)
                val listenerWarnFg = if (isDarkTheme) Color(0xFFFFD180) else Color(0xFF92400E)
                val accessSegmentShape = expressiveSegmentShape(1, 2)
                val accessRowInteraction = remember { MutableInteractionSource() }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressScale(accessRowInteraction, targetScale = SpendTrackMotion.ScaleRow)
                        .clip(accessSegmentShape)
                        .clickable(interactionSource = accessRowInteraction, indication = LocalIndication.current) {
                            haptics.click()
                            openNotificationListenerSettings(context)
                        },
                    shape = accessSegmentShape,
                    color = colors.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                            .animateContentSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(
                                        color = when {
                                            !hasNotificationAccess -> colors.errorContainer
                                            isListenerBound -> listenerBoundBg
                                            else -> listenerWarnBg
                                        },
                                        shape = RoundedCornerShape(14.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AdminPanelSettings,
                                    contentDescription = null,
                                    tint = when {
                                        !hasNotificationAccess -> colors.onErrorContainer
                                        isListenerBound -> listenerBoundFg
                                        else -> listenerWarnFg
                                    },
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Notification Access",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = when {
                                        !hasNotificationAccess ->
                                            "Tap to grant Notification Access in Android Settings"
                                        isListenerBound -> {
                                            val connectedSuffix = lastConnectedAtMs
                                                ?.let { formatDraftTimestamp(it) }
                                                ?.takeIf { it.isNotBlank() }
                                                ?.let { " • Connected $it" }
                                                .orEmpty()
                                            "Granted — live listener active locally$connectedSuffix"
                                        }
                                        else ->
                                            "Permission granted, waiting for Android / HyperOS service bind"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = colors.onSurfaceVariant
                            )
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DraftPill(
                                text = if (hasNotificationAccess) {
                                    "Notification Access: Granted"
                                } else {
                                    "Notification Access: Not Granted"
                                },
                                containerColor = if (hasNotificationAccess) colors.primaryContainer else colors.errorContainer,
                                contentColor = if (hasNotificationAccess) colors.onPrimaryContainer else colors.onErrorContainer
                            )
                            DraftPill(
                                text = if (hasNotificationAccess && isListenerBound) {
                                    "Bound & Listening"
                                } else {
                                    "Disconnected"
                                },
                                containerColor = when {
                                    hasNotificationAccess && isListenerBound -> listenerBoundBg
                                    hasNotificationAccess && !isListenerBound -> listenerWarnBg
                                    else -> colors.surfaceContainerHighest
                                },
                                contentColor = when {
                                    hasNotificationAccess && isListenerBound -> listenerBoundFg
                                    hasNotificationAccess && !isListenerBound -> listenerWarnFg
                                    else -> colors.onSurfaceVariant
                                }
                            )
                        }

                        AnimatedVisibility(visible = hasNotificationAccess && !isListenerBound) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val rebindInt = remember { MutableInteractionSource() }
                                FilledTonalButton(
                                    onClick = {
                                        haptics.click()
                                        rebindRequested = true
                                        showRebindSettingsFallback = false
                                        SpendWiseNotificationListenerService.requestRebindIfGranted(context)
                                    },
                                    shapes = ButtonDefaults.shapes(),
                                    interactionSource = rebindInt,
                                    modifier = Modifier.pressScale(rebindInt, SpendTrackMotion.ScaleButton)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Rebind Listener")
                                }
                                if (showRebindSettingsFallback) {
                                    val settingsInt = remember { MutableInteractionSource() }
                                    OutlinedButton(
                                        onClick = {
                                            haptics.click()
                                            openNotificationListenerSettings(context)
                                        },
                                        shapes = ButtonDefaults.shapes(),
                                        interactionSource = settingsInt,
                                        modifier = Modifier.pressScale(settingsInt, SpendTrackMotion.ScaleButton)
                                    ) {
                                        Text("Open Access Settings")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Self-Transfer Detection
        item { ExpressiveSettingsSectionHeader("Self-Transfer Detection", Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)) }
        item {
            val parsedAliases = remember(selfTransferNamesInput) {
                NotificationAutoDraftPreferences.parseSelfTransferNames(selfTransferNamesInput)
            }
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
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ExpressiveTonalIconBadge(
                            icon = Icons.Outlined.PersonOutline,
                            contentDescription = null,
                            containerColor = colors.secondaryContainer,
                            contentColor = colors.onSecondaryContainer,
                            polygon = MaterialShapes.Cookie9Sided,
                            size = 40.dp,
                            iconSize = 20.dp
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Your Name (Self-Transfer Detection)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface
                            )
                            Text(
                                text = "Detects UPI self-transfers between your own accounts 100% offline",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedTextField(
                        value = selfTransferNamesInput,
                        onValueChange = { updated ->
                            selfTransferNamesInput = updated
                            NotificationAutoDraftPreferences.setSelfTransferNamesRaw(context, updated)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Legal Name & Optional Aliases") },
                        placeholder = { Text("e.g. Aarav Mohan Sharma, Aarav Sharma") },
                        supportingText = {
                            Text("Separate multiple aliases with commas. Opposite-leg bank & UPI alerts also pair automatically.")
                        },
                        shape = MaterialTheme.shapes.medium,
                        singleLine = false,
                        maxLines = 3
                    )

                    if (parsedAliases.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            parsedAliases.forEach { alias ->
                                DraftPill(
                                    text = alias,
                                    containerColor = colors.primaryContainer.copy(alpha = 0.7f),
                                    contentColor = colors.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }

        // Quick Actions and Tools
        item { ExpressiveSettingsSectionHeader("Quick Actions and Tools", Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)) }
        item {
            ExpressiveSettingsGroupCard {
                ExpressiveSettingsRow(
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
                    shape = expressiveSegmentShape(0, 3),
                    iconBoxSize = 40.dp,
                    iconSize = 21.dp,
                    horizontalSpacing = 14.dp,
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
                ExpressiveSettingsRow(
                    title = "Transaction Drafts Inbox",
                    sub = if (pendingDraftCount > 0) "$pendingDraftCount drafts awaiting review" else "Review, approve, or edit captured drafts",
                    icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                    iconContainerColor = colors.tertiaryContainer,
                    iconTintColor = colors.onTertiaryContainer,
                    shape = expressiveSegmentShape(1, 3),
                    iconBoxSize = 40.dp,
                    iconSize = 21.dp,
                    horizontalSpacing = 14.dp,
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
                ExpressiveSettingsRow(
                    title = "Test Parser Sandbox",
                    sub = "Paste sample SMS or UPI alerts without saving to your ledger",
                    icon = Icons.Outlined.Science,
                    iconContainerColor = colors.surfaceContainerHigh,
                    iconTintColor = colors.primary,
                    shape = expressiveSegmentShape(2, 3),
                    iconBoxSize = 40.dp,
                    iconSize = 21.dp,
                    horizontalSpacing = 14.dp,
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

        // Hyper Island & Android 16+ Live Updates
        item {
            ExpressiveSettingsSectionHeader(
                "Hyper Island & Live Updates",
                Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)
            )
        }
        item {
            val status = islandStatus
            val diagnostic = lastDiagnostic?.takeIf { islandEnabled && it.engineMode == islandEngineMode }
            val resolvedPath = remember(islandEnabled, islandEngineMode, status) {
                status?.let {
                    IslandRoutingPolicy.resolvePath(
                        isEnabled = islandEnabled,
                        mode = islandEngineMode,
                        status = it,
                    )
                } ?: ResolvedIslandPath.STANDARD_FALLBACK
            }
            val reducedMotion = rememberReducedMotionEnabled()

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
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
                                icon = Icons.Outlined.DynamicFeed,
                                contentDescription = null,
                                containerColor = if (islandEnabled) colors.primaryContainer else colors.surfaceContainerHigh,
                                contentColor = if (islandEnabled) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                polygon = MaterialShapes.Cookie9Sided,
                                size = 40.dp,
                                iconSize = 20.dp
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Hyper Island & Live Updates",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface
                                )
                                Text(
                                    text = if (islandEnabled) {
                                        "Preferred engine: ${resolvedPath.label}"
                                    } else {
                                        "Disabled — using standard per-draft notifications"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = islandEnabled,
                            onCheckedChange = { enabled ->
                                haptics.selection()
                                islandEnabled = enabled
                                IslandNotificationPreferences.setEnabled(context, enabled)
                                LiveUpdateNotificationHelper.cancelActiveTest(context)
                                coroutineScope.launch(Dispatchers.IO) {
                                    DraftNotificationHelper.syncUnifiedDraftQueue(context, allowReFloat = false)
                                }
                            },
                            thumbContent = {
                                Icon(
                                    imageVector = if (islandEnabled) Icons.Default.Check else Icons.Default.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(SwitchDefaults.IconSize)
                                )
                            }
                        )
                    }

                    // Live OS Diagnostics
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceContainer
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Live Device Diagnostics",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val promotedText = when {
                                    status == null -> "Android 16 Live Updates: Checking…"
                                    !status.supportsAndroidLiveUpdates -> "Android ${status.sdkInt}: Standard Mode"
                                    status.canPostPromotedNotifications -> "Live Updates: Permitted"
                                    else -> "Live Updates: Permission Off"
                                }
                                DraftPill(
                                    text = promotedText,
                                    containerColor = when {
                                        status?.canPostPromotedNotifications == true -> colors.primaryContainer
                                        status?.supportsAndroidLiveUpdates == true -> colors.errorContainer
                                        else -> colors.surfaceContainerHigh
                                    },
                                    contentColor = when {
                                        status?.canPostPromotedNotifications == true -> colors.onPrimaryContainer
                                        status?.supportsAndroidLiveUpdates == true -> colors.onErrorContainer
                                        else -> colors.onSurfaceVariant
                                    }
                                )

                                val hyperOsText = when {
                                    status == null -> "HyperOS: Checking…"
                                    status.isHyperOs -> {
                                        val osLabel = status.hyperOsIncremental ?: status.hyperOsVersionName ?: "HyperOS"
                                        val focusState = if (status.hyperIslandKitSupported || status.hasHyperOsFocusPermission) {
                                            "Focus permitted"
                                        } else {
                                            "Bridge/Fallback"
                                        }
                                        "$osLabel · $focusState"
                                    }
                                    else -> "HyperOS: Not Xiaomi"
                                }
                                DraftPill(
                                    text = hyperOsText,
                                    containerColor = if (status?.isHyperOs == true) colors.secondaryContainer else colors.surfaceContainerHigh,
                                    contentColor = if (status?.isHyperOs == true) colors.onSecondaryContainer else colors.onSurfaceVariant
                                )

                            }

                            if (diagnostic != null) {
                                val engine = if (diagnostic.postedPath != null && diagnostic.postedPath != diagnostic.attemptedPath) {
                                    "${diagnostic.attemptedPath.label} → ${diagnostic.postedPath.label}"
                                } else {
                                    diagnostic.attemptedPath.label
                                }
                                Text(
                                    text = "${diagnostic.label} #${diagnostic.notificationId} · $engine",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                                Text(
                                    text = listOfNotNull(diagnostic.statusLabel, diagnostic.reason).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                                TextButton(onClick = { showIslandDiagnosticDetails = !showIslandDiagnosticDetails }) {
                                    Text(if (showIslandDiagnosticDetails) "Hide details" else "Diagnostic details")
                                }
                                AnimatedVisibility(visible = showIslandDiagnosticDetails) {
                                    SelectionContainer {
                                        val summary = remember(diagnostic) { diagnostic.debugSummary() }
                                        Text(summary, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            } else {
                                Text("No attempts in this mode yet", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }

                    // Deep links to OS settings
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                haptics.click()
                                IslandCapabilities.openPromotionSettings(context)
                            },
                            shapes = ButtonDefaults.shapes()
                        ) {
                            Text("Promotion Settings")
                        }
                        OutlinedButton(
                            onClick = {
                                haptics.click()
                                IslandCapabilities.openChannelSettings(
                                    context,
                                    diagnostic?.channel?.id ?: IslandNotificationChannels.CHANNEL_DRAFT_PILLS,
                                )
                            },
                            shapes = ButtonDefaults.shapes()
                        ) {
                            Text("Notification Channels")
                        }
                        if (status?.isXiaomiBrand == true || status?.isHyperOs == true) {
                            OutlinedButton(
                                onClick = {
                                    haptics.click()
                                    openHyperOsAutostartSettings(context)
                                },
                                shapes = ButtonDefaults.shapes()
                            ) {
                                Text("HyperOS Autostart")
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = islandEnabled,
                        enter = SpendTrackMotion.expandEnter(reducedMotion),
                        exit = SpendTrackMotion.expandExit(reducedMotion),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.25f))

                            // Engine Mode Selector
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Engine Mode",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    IslandEngineMode.entries.forEach { mode ->
                                        FilterChip(
                                            selected = islandEngineMode == mode,
                                            onClick = {
                                                if (islandEngineMode != mode) {
                                                    haptics.selection()
                                                    IslandNotificationPreferences.setEngineMode(context, mode)
                                                    LiveUpdateNotificationHelper.cancelActiveTest(context)
                                                    islandEngineMode = mode
                                                }
                                            },
                                            label = { Text(mode.label) }
                                        )
                                    }
                                }
                                Text(
                                    text = islandEngineMode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }

                            // Instant Pill Timeout & Urgent Due Window
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "HyperOS Instant Draft Pill Timeout",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(10_000L to "10s", 15_000L to "15s", 30_000L to "30s").forEach { (ms, label) ->
                                        FilterChip(
                                            selected = islandTimeoutMs == ms,
                                            onClick = {
                                                haptics.selection()
                                                islandTimeoutMs = ms
                                                IslandNotificationPreferences.setInstantPillTimeoutMs(context, ms)
                                            },
                                            label = { Text(label) }
                                        )
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Urgent Reminder Live Pill Window",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(-1 to "Off", 0 to "Due Today", 1 to "≤ 1 Day", 2 to "≤ 2 Days").forEach { (days, label) ->
                                        FilterChip(
                                            selected = urgentReminderDays == days,
                                            onClick = {
                                                haptics.selection()
                                                urgentReminderDays = days
                                                IslandNotificationPreferences.setUrgentReminderDays(context, days)
                                            },
                                            label = { Text(label) }
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        haptics.selection()
                                        val next = !importProgressEnabled
                                        importProgressEnabled = next
                                        IslandNotificationPreferences.setImportProgressEnabled(context, next)
                                    }
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "PDF Import Progress Pill",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.onSurface
                                    )
                                    Text(
                                        text = "Show live ProgressStyle pill while parsing and importing statement batches",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = importProgressEnabled,
                                    onCheckedChange = { enabled ->
                                        haptics.selection()
                                        importProgressEnabled = enabled
                                        IslandNotificationPreferences.setImportProgressEnabled(context, enabled)
                                    }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.25f))

                    // On-Device Verification Triggers
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "On-Device Verification",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface
                        )
                        FilterChip(
                            selected = delayTestLaunch,
                            onClick = {
                                haptics.selection()
                                delayTestLaunch = !delayTestLaunch
                            },
                            label = {
                                Text(if (delayTestLaunch) "3s Delay: ON" else "3s Delay: OFF")
                            }
                        )
                    }
                    AnimatedVisibility(
                        visible = testRunnerState.countdownSeconds > 0,
                        enter = SpendTrackMotion.expandEnter(reducedMotion),
                        exit = SpendTrackMotion.expandExit(reducedMotion),
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = colors.primaryContainer
                        ) {
                            Text(
                                text = "${testRunnerState.countdownSeconds}… Swipe Home now so SystemUI renders the Island pill",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = colors.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val instantCountingDown =
                            testRunnerState.activeKind == IslandTestKind.INSTANT_PILL &&
                                testRunnerState.countdownSeconds > 0
                        val progressActive = testRunnerState.activeKind == IslandTestKind.ONGOING_PROGRESS
                        val delaySeconds = if (delayTestLaunch) 3 else 0

                        Button(
                            onClick = {
                                haptics.click()
                                if (instantCountingDown) {
                                    LiveUpdateNotificationHelper.cancelActiveTest(context)
                                } else {
                                    LiveUpdateNotificationHelper.startTestInstantDraftPill(
                                        context = context,
                                        delaySeconds = delaySeconds,
                                    )
                                }
                            },
                            shapes = ButtonDefaults.shapes()
                        ) {
                            Text(
                                if (instantCountingDown) {
                                    "${testRunnerState.countdownSeconds}… Swipe Home · Cancel"
                                } else {
                                    "Test Instant Draft Pill"
                                }
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                haptics.click()
                                if (progressActive) {
                                    LiveUpdateNotificationHelper.cancelActiveTest(context)
                                } else {
                                    LiveUpdateNotificationHelper.startTestOngoingProgress(
                                        context = context,
                                        delaySeconds = delaySeconds,
                                    )
                                }
                            },
                            shapes = ButtonDefaults.shapes()
                        ) {
                            Text(
                                when {
                                    progressActive && testRunnerState.countdownSeconds > 0 ->
                                        "${testRunnerState.countdownSeconds}… Swipe Home · Cancel"
                                    progressActive && testRunnerState.progressStep > 0 ->
                                        "Cancel Progress (${testRunnerState.progressStep}/${testRunnerState.progressTotal})"
                                    else -> "Test Ongoing Progress"
                                }
                            )
                        }
                    }
                }
            }
        }

        // Background Reliability Card
        item { ExpressiveSettingsSectionHeader("Background Reliability", Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)) }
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
                            text = "HyperOS / MIUI / ColorOS tip: Enable Background Autostart, lock SpendWise in Recents (so SwipeUpClean will not unbind the listener), and set Battery to Unrestricted.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val batteryInt = remember { MutableInteractionSource() }
                        Button(
                            onClick = {
                                haptics.click()
                                openAppBatterySettings(context)
                            },
                            shapes = ButtonDefaults.shapes(),
                            interactionSource = batteryInt,
                            modifier = Modifier.pressScale(batteryInt, SpendTrackMotion.ScaleButton)
                        ) {
                            Text(if (ignoringBatteryOpt) "App Battery Info" else "Set Unrestricted")
                        }
                        val autostartInt = remember { MutableInteractionSource() }
                        FilledTonalButton(
                            onClick = {
                                haptics.click()
                                openHyperOsAutostartSettings(context)
                            },
                            shapes = ButtonDefaults.shapes(),
                            interactionSource = autostartInt,
                            modifier = Modifier.pressScale(autostartInt, SpendTrackMotion.ScaleButton)
                        ) {
                            Text("HyperOS Autostart")
                        }
                        if (!ignoringBatteryOpt) {
                            val optListInt = remember { MutableInteractionSource() }
                            OutlinedButton(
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

        // Email Notifications
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ExpressiveSettingsSectionHeader("Email Notifications", Modifier.padding(start = 16.dp, bottom = 4.dp))
                TextButton(
                    onClick = {
                        haptics.selection()
                        showAllEmailApps = !showAllEmailApps
                    },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(if (showAllEmailApps) "Installed Only" else "Show All (${emailApps.size})")
                }
            }
        }

        item {
            ExpressiveSettingsGroupCard {
                ExpressiveSettingsRow(
                    title = "Email Notifications",
                    sub = when {
                        !autoDraftEnabled -> "Enable Auto-Draft above to capture email alerts"
                        emailNotificationsEnabled -> "Captures bank & UPI transaction email alerts 100% offline"
                        else -> "Disabled — email client notifications are ignored"
                    },
                    icon = Icons.Outlined.MarkEmailRead,
                    iconContainerColor = colors.secondaryContainer,
                    iconTintColor = colors.onSecondaryContainer,
                    shape = expressiveSegmentShape(0, displayedEmailApps.size + 1),
                    iconBoxSize = 40.dp,
                    iconSize = 21.dp,
                    horizontalSpacing = 14.dp,
                    trailing = {
                        Switch(
                            checked = emailNotificationsEnabled,
                            enabled = autoDraftEnabled,
                            onCheckedChange = { enabled ->
                                haptics.selection()
                                emailNotificationsEnabled = enabled
                                NotificationAutoDraftPreferences.setEmailNotificationsEnabled(context, enabled)
                            },
                            thumbContent = {
                                Icon(
                                    imageVector = if (emailNotificationsEnabled) Icons.Default.Check else Icons.Default.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(SwitchDefaults.IconSize)
                                )
                            }
                        )
                    },
                    onClick = {
                        if (autoDraftEnabled) {
                            haptics.selection()
                            emailNotificationsEnabled = !emailNotificationsEnabled
                            NotificationAutoDraftPreferences.setEmailNotificationsEnabled(context, emailNotificationsEnabled)
                        }
                    }
                )
                displayedEmailApps.forEachIndexed { index, item ->
                    ExpressiveSettingsRow(
                        title = item.spec.displayName,
                        sub = if (item.isInstalled) "Monitored email client" else "Email client · Not installed",
                        icon = Icons.Outlined.Email,
                        iconContainerColor = colors.surfaceContainerHigh,
                        iconTintColor = colors.primary,
                        shape = expressiveSegmentShape(index + 1, displayedEmailApps.size + 1),
                        iconBoxSize = 40.dp,
                        iconSize = 21.dp,
                        horizontalSpacing = 14.dp,
                        trailing = {
                            Switch(
                                checked = item.isEnabled,
                                enabled = autoDraftEnabled && emailNotificationsEnabled,
                                onCheckedChange = { enabled ->
                                    haptics.selection()
                                    NotificationAutoDraftPreferences.setPackageEnabled(
                                        context,
                                        item.spec.packageName,
                                        enabled
                                    )
                                    appList = appList.map {
                                        if (it.spec.packageName == item.spec.packageName) it.copy(isEnabled = enabled) else it
                                    }
                                }
                            )
                        },
                        onClick = {
                            if (autoDraftEnabled && emailNotificationsEnabled) {
                                haptics.selection()
                                val next = !item.isEnabled
                                NotificationAutoDraftPreferences.setPackageEnabled(
                                    context,
                                    item.spec.packageName,
                                    next
                                )
                                appList = appList.map {
                                    if (it.spec.packageName == item.spec.packageName) it.copy(isEnabled = next) else it
                                }
                            }
                        }
                    )
                }
            }
        }

        item {
            val hintBg = if (emailPreviewMissingDetected) {
                colors.tertiaryContainer.copy(alpha = 0.72f)
            } else {
                colors.surfaceContainer
            }
            val hintFg = if (emailPreviewMissingDetected) {
                colors.onTertiaryContainer
            } else {
                colors.onSurfaceVariant
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = hintBg
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (emailPreviewMissingDetected) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Email preview missing on recent bank alert",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = hintFg
                            )
                            TextButton(
                                onClick = {
                                    haptics.selection()
                                    emailPreviewMissingDetected = false
                                    NotificationAutoDraftPreferences.setEmailPreviewMissingDetected(context, false)
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("Got it", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Text(
                        text = "Gmail setup tip: Enable \"Notify for every message\" and \"Email preview\" in Gmail settings so sub-limit bank and UPI alerts include full transaction details.",
                        style = MaterialTheme.typography.bodySmall,
                        color = hintFg
                    )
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
                ExpressiveSettingsSectionHeader("Allowed Apps", Modifier.padding(start = 16.dp, bottom = 4.dp))
                TextButton(
                    onClick = {
                        haptics.selection()
                        showAllSupportedApps = !showAllSupportedApps
                    },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(if (showAllSupportedApps) "Installed Only" else "Show All (${nonEmailApps.size})")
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
                ExpressiveSettingsGroupCard {
                    displayedApps.forEachIndexed { index, item ->
                        ExpressiveSettingsRow(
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
                                AppCategory.EMAIL -> Icons.Outlined.Email
                            },
                            iconContainerColor = colors.surfaceContainerHigh,
                            iconTintColor = colors.primary,
                            shape = expressiveSegmentShape(index, displayedApps.size),
                            iconBoxSize = 40.dp,
                            iconSize = 21.dp,
                            horizontalSpacing = 14.dp,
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
                                        appList = appList.map {
                                            if (it.spec.packageName == item.spec.packageName) it.copy(isEnabled = enabled) else it
                                        }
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
                                appList = appList.map {
                                    if (it.spec.packageName == item.spec.packageName) it.copy(isEnabled = next) else it
                                }
                            }
                        )
                    }
                }
            }
        }

        // Muted Senders
        item { ExpressiveSettingsSectionHeader("Muted Senders", Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)) }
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
                ExpressiveSettingsGroupCard {
                    mutedRules.forEachIndexed { index, rule ->
                        val title = rule.keyword.ifBlank { AllowlistedApps.displayName(rule.sourcePackage) }
                        val sub = if (rule.sourcePackage != null) {
                            "App: ${AllowlistedApps.displayName(rule.sourcePackage)}"
                        } else {
                            "All allowlisted apps"
                        }
                        ExpressiveSettingsRow(
                            title = title,
                            sub = sub,
                            icon = Icons.Outlined.NotificationsOff,
                            iconContainerColor = colors.errorContainer.copy(alpha = 0.7f),
                            iconTintColor = colors.onErrorContainer,
                            shape = expressiveSegmentShape(index, mutedRules.size),
                            iconBoxSize = 40.dp,
                            iconSize = 21.dp,
                            horizontalSpacing = 14.dp,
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
            item { ExpressiveSettingsSectionHeader("Learned Merchant Rules", Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)) }
            item {
                ExpressiveSettingsGroupCard {
                    merchantRules.forEachIndexed { index, rule ->
                        val catName = if (rule.defaultType == TransactionType.TRANSFER) {
                            "Transfer"
                        } else {
                            categoryMap[rule.categoryId]?.name ?: "Uncategorized"
                        }
                        ExpressiveSettingsRow(
                            title = OfflineTransactionParser.toTitleCase(rule.normalizedMerchant),
                            sub = "$catName · ${rule.matchCount} ${if (rule.matchCount == 1) "match" else "matches"}",
                            icon = Icons.Outlined.BookmarkAdded,
                            iconContainerColor = colors.primaryContainer.copy(alpha = 0.75f),
                            iconTintColor = colors.onPrimaryContainer,
                            shape = expressiveSegmentShape(index, merchantRules.size),
                            iconBoxSize = 40.dp,
                            iconSize = 21.dp,
                            horizontalSpacing = 14.dp,
                            onClick = null,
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
    onEvaluate: suspend (CapturedNotificationInput, Boolean, Boolean, Set<String>, Set<String>) -> SandboxTestResult,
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
    var selfNamesInput by remember { mutableStateOf(NotificationAutoDraftPreferences.getSelfTransferNamesRaw(context)) }
    var testResult by remember { mutableStateOf<SandboxTestResult?>(null) }
    var eventsExpanded by remember { mutableStateOf(false) }
    var refreshedEvents by remember { mutableStateOf<List<ListenerEventLogEntity>?>(null) }

    LaunchedEffect(recentListenerEvents) {
        refreshedEvents = null
    }
    val displayedEvents = refreshedEvents ?: recentListenerEvents

    val samples = remember {
        listOf(
            "Slice Income" to Triple("indwin.c3.shareapp", "UPI payment received!", "You’ve got ₹1 from NEHA VERMA in your slice bank a/c xx1234. Avl. Bal. ₹333.45"),
            "Slice SFB" to Triple("indwin.c3.shareapp", "Slice SFB", "Rs.250.00 debited from Slice SFB A/c XX1234 on 20-11-26 to SWIGGY INDIA. UPI Ref 612345678901. Avl Bal Rs.15,400.00"),
            "HDFC Card" to Triple("com.google.android.apps.messaging", "AD-HDFCBK", "Alert: INR 1,299.00 spent on HDFC Bank Credit Card XX5678 at AMAZON PAY INDIA on 20-11-26. Avl Lmt INR 88,701.00"),
            "GPay" to Triple("com.google.android.apps.nbu.paisa.user", "Swiggy", "Paid ₹340.00 to Zomato via UPI. Ref: 612345678902"),
            "Email Alert" to Triple("com.google.android.gm", "HDFC Bank InstaAlerts", "Dear Customer, Rs. 150.00 has been debited from account **5678 to VPA chaipoint@okhdfcbank CHAI POINT on 05-12-26. Your UPI transaction reference number is 612345678903."),
            "Self Debit" to Triple("com.android.mms", "AD-HDFCBK", "Sent Rs.2.00 From HDFC Bank A/C *5678 To AARAV SHARMA On 01-12-26 Ref 612345678904"),
            "Self Credit" to Triple("indwin.c3.shareapp", "UPI payment received!", "You’ve got ₹2 from AARAV SHARMA in your slice bank a/c xx1234. Avl. Bal. ₹335.45"),
            "Self Transfer" to Triple("com.google.android.apps.messaging", "HDFC Bank", "Paid ₹15,000.00 from HDFC XX1234 towards HDFC Credit Card XX5678 bill payment. Ref 612345678905"),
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
                OutlinedTextField(
                    value = selfNamesInput,
                    onValueChange = { selfNamesInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Your Name / Aliases (Optional Self-Transfer Context)") },
                    placeholder = { Text("e.g. Aarav Mohan Sharma, Aarav Sharma") },
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true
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
                        val selfNames = NotificationAutoDraftPreferences.parseSelfTransferNames(selfNamesInput)
                        val input = CapturedNotificationInput(
                            sourcePackage = choice.packageName,
                            postedAt = System.currentTimeMillis(),
                            title = sampleTitle,
                            text = sampleText,
                            bigText = sampleText
                        )
                        scope.launch {
                            testResult = onEvaluate(input, choice.checkAllowlist, pkgEnabled, customSet, selfNames)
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
                    val reducedMotion = rememberReducedMotionEnabled()
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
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
                                if (res.type == TransactionType.TRANSFER) {
                                    SandboxOutputRow(
                                        label = "From Account",
                                        value = res.matchedAccount?.let { acc ->
                                            if (acc.maskedNumber.isNotBlank()) "${acc.name} (•••• ${acc.maskedNumber.takeLast(4)})"
                                            else acc.name
                                        } ?: "Select source"
                                    )
                                    SandboxOutputRow(
                                        label = "To Account",
                                        value = res.destinationAccount?.let { acc ->
                                            if (acc.maskedNumber.isNotBlank()) "${acc.name} (•••• ${acc.maskedNumber.takeLast(4)})"
                                            else acc.name
                                        } ?: "Select destination"
                                    )
                                } else {
                                    SandboxOutputRow(
                                        label = "Matched Account",
                                        value = res.matchedAccount?.let { acc ->
                                            if (acc.maskedNumber.isNotBlank()) "${acc.name} (•••• ${acc.maskedNumber.takeLast(4)})"
                                            else acc.name
                                        } ?: "No matching account"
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
    val reducedMotion = rememberReducedMotionEnabled()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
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

            AnimatedVisibility(
                visible = expanded,
                enter = SpendTrackMotion.expandEnter(reducedMotion),
                exit = SpendTrackMotion.expandExit(reducedMotion),
            ) {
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
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold).tabular(),
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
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

private fun openHyperOsAutostartSettings(context: Context) {
    val candidates = listOf(
        Intent().apply {
            component = ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
            )
        },
        Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT)
    )
    for (intent in candidates) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(intent) }.isSuccess) {
            return
        }
    }
    openAppBatterySettings(context)
}
