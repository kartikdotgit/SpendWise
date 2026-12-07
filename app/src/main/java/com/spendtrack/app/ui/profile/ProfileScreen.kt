package com.spendtrack.app.ui.profile

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.spendtrack.app.sync.remote.CloudAuthState
import com.spendtrack.app.sync.remote.SyncErrorSanitizer
import com.spendtrack.app.sync.ui.formatRelativeSyncTime
import com.spendtrack.app.ui.ActionIcon
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveAuthTextField
import com.spendtrack.app.ui.components.ExpressiveCountBadge
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveSettingsGroupCard
import com.spendtrack.app.ui.components.ExpressiveSettingsRow
import com.spendtrack.app.ui.components.ExpressiveSettingsSectionHeader
import com.spendtrack.app.ui.components.ExpressiveSplitActionBar
import com.spendtrack.app.ui.components.ExpressiveSwitch
import com.spendtrack.app.ui.components.expressiveSegmentShape
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    biometricEnabled: Boolean,
    onBiometricPreferenceChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenSignUp: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenAutoDraft: () -> Unit,
    onImportStatement: () -> Unit,
    onOpenData: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()
    val colors = MaterialTheme.colorScheme
    val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val viewModel: ProfileViewModel = viewModel(
        factory = remember(context) {
            ProfileViewModel.provideFactory(context.applicationContext)
        },
    )
    val uiState by viewModel.uiState.collectAsState()

    LaunchedEffect(viewModel) {
        viewModel.refresh()
    }
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showEditSheet by rememberSaveable { mutableStateOf(false) }
    var editNameInput by rememberSaveable { mutableStateOf("") }
    var showSignOutDialog by rememberSaveable { mutableStateOf(false) }

    val authState = uiState.authState
    val syncState = uiState.syncUiState

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp + navBarsBottom),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Profile",
                subtitle = "Identity, sync & privacy",
                onBack = onBack,
                trailingContent = {
                    ActionIcon(
                        icon = Icons.Outlined.Edit,
                        description = "Edit profile",
                        onClick = {
                            haptics.click()
                            editNameInput = uiState.displayName
                            showEditSheet = true
                        },
                    )
                },
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }

        // Hero Identity Card
        item {
            val statusLabel = when (authState) {
                is CloudAuthState.SignedIn -> "Cloud Sync On"
                CloudAuthState.SignedOut -> "Sync Paused"
                is CloudAuthState.CrossAccountConflict -> "Sync Paused"
                CloudAuthState.Disabled, CloudAuthState.Unconfigured -> "Offline-first"
            }
            val heroInteraction = remember { MutableInteractionSource() }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressScale(heroInteraction, targetScale = 0.99f)
                    .clip(RoundedCornerShape(28.dp))
                    .clickable(interactionSource = heroInteraction, indication = LocalIndication.current) {
                        haptics.click()
                        editNameInput = uiState.displayName
                        showEditSheet = true
                    },
                shape = RoundedCornerShape(28.dp),
                color = colors.primaryContainer,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(64.dp),
                        shape = MaterialShapes.Cookie12Sided.toShape(),
                        color = colors.onPrimaryContainer.copy(alpha = 0.14f),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = uiState.initials,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = colors.onPrimaryContainer,
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = uiState.resolvedDisplayName,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = colors.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = uiState.signedInEmail ?: "Local device ledger · No account linked",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onPrimaryContainer.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Surface(
                            shape = CircleShape,
                            color = colors.onPrimaryContainer.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }

        // 2-Column Bento Row: Accounts + Sync Status
        item {
            val syncHeadline = when {
                authState !is CloudAuthState.SignedIn -> "Local only"
                syncState.isSyncing -> "Syncing…"
                syncState.pendingCount > 0 -> "${syncState.pendingCount} pending"
                else -> "Up to date"
            }
            val syncSubtitle = when {
                authState is CloudAuthState.SignedIn -> formatRelativeSyncTime(syncState.lastSyncedAtEpochMs)
                authState is CloudAuthState.SignedOut -> "Sign in to sync"
                else -> "On-device only"
            }
            val syncIcon = when (authState) {
                is CloudAuthState.SignedIn -> Icons.Outlined.CloudDone
                CloudAuthState.SignedOut -> Icons.Outlined.CloudSync
                else -> Icons.Outlined.CloudOff
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ProfileBentoTile(
                    title = "Accounts",
                    valueText = "${uiState.accountCount}",
                    subtitle = "Accounts & cards",
                    icon = Icons.Outlined.AccountBalanceWallet,
                    iconContainerColor = colors.secondaryContainer,
                    iconTintColor = colors.onSecondaryContainer,
                    onClick = {
                        haptics.click()
                        onOpenAccounts()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                ProfileBentoTile(
                    title = "Sync Status",
                    valueText = syncHeadline,
                    subtitle = syncSubtitle,
                    icon = syncIcon,
                    iconContainerColor = if (authState is CloudAuthState.SignedIn) {
                        colors.primaryContainer
                    } else {
                        colors.surfaceContainerHigh
                    },
                    iconTintColor = if (authState is CloudAuthState.SignedIn) {
                        colors.onPrimaryContainer
                    } else {
                        colors.onSurfaceVariant
                    },
                    onClick = if (authState is CloudAuthState.SignedIn && !syncState.isSyncing) {
                        {
                            haptics.click()
                            viewModel.syncNow()
                        }
                    } else null,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        }

        // Optional Feedback Banner
        if (!uiState.feedbackMessage.isNullOrBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = uiState.feedbackMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { viewModel.clearFeedback() },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss",
                                tint = colors.onSecondaryContainer,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }

        // Cloud Sync (Optional) Card
        item {
            val toggleChecked = authState is CloudAuthState.SignedOut || authState is CloudAuthState.SignedIn
            val canToggle = authState !is CloudAuthState.Unconfigured && !uiState.isSyncToggleBusy && !uiState.isSigningOut
            val (headerIcon, headerBg, headerTint) = when (authState) {
                is CloudAuthState.SignedIn -> Triple(Icons.Outlined.CloudDone, colors.primaryContainer, colors.onPrimaryContainer)
                is CloudAuthState.CrossAccountConflict -> Triple(Icons.Outlined.WarningAmber, colors.errorContainer, colors.onErrorContainer)
                CloudAuthState.SignedOut -> Triple(Icons.Outlined.CloudSync, colors.secondaryContainer, colors.onSecondaryContainer)
                CloudAuthState.Disabled, CloudAuthState.Unconfigured -> Triple(Icons.Outlined.CloudOff, colors.surfaceContainerHighest, colors.onSurfaceVariant)
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = colors.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .background(headerBg, RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = headerIcon,
                                contentDescription = null,
                                tint = headerTint,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Cloud Sync (Optional)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                            )
                            Text(
                                text = "Off by default. Raw PDFs, SMS, and notification text stay strictly on-device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        ExpressiveSwitch(
                            checked = toggleChecked,
                            enabled = canToggle,
                            onCheckedChange = { checked ->
                                viewModel.setCloudSyncEnabled(checked)
                            },
                        )
                    }

                    when (authState) {
                        CloudAuthState.Unconfigured -> {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colors.surfaceContainer,
                            ) {
                                Text(
                                    text = "Supabase is not configured yet. Add SUPABASE_URL and SUPABASE_ANON_KEY to local.properties (see supabase/README.md).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }

                        CloudAuthState.Disabled, CloudAuthState.SignedOut -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Button(
                                    onClick = {
                                        haptics.click()
                                        onOpenLogin()
                                    },
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 46.dp),
                                ) {
                                    Text("Log In")
                                }
                                FilledTonalButton(
                                    onClick = {
                                        haptics.click()
                                        onOpenSignUp()
                                    },
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 46.dp),
                                ) {
                                    Text("Create Account")
                                }
                            }
                        }

                        is CloudAuthState.CrossAccountConflict -> {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colors.errorContainer,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Different Account Detected",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onErrorContainer,
                                    )
                                    Text(
                                        text = "This device previously synced with another user (${authState.previousUserId.take(8)}…). Sign in with the original account to avoid merging separate ledgers.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onErrorContainer,
                                    )
                                    TextButton(
                                        onClick = {
                                            haptics.click()
                                            viewModel.dismissConflictWarning()
                                        },
                                    ) {
                                        Text("Dismiss", color = colors.onErrorContainer)
                                    }
                                }
                            }
                        }

                        is CloudAuthState.SignedIn -> {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colors.surfaceContainer,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = authState.email ?: authState.userId,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 8.dp),
                                        )
                                        val badgeText = when {
                                            syncState.isSyncing -> "Syncing…"
                                            syncState.pendingCount > 0 -> "${syncState.pendingCount} pending"
                                            else -> "Up to date"
                                        }
                                        ExpressiveCountBadge(badgeText)
                                    }
                                    val relativeLastSynced = formatRelativeSyncTime(syncState.lastSyncedAtEpochMs)
                                    val statusText = when {
                                        syncState.isSyncing -> "Syncing changes with Supabase…"
                                        syncState.pendingCount > 0 ->
                                            "Last synced: $relativeLastSynced · ${syncState.pendingCount} pending"
                                        else -> "Last synced: $relativeLastSynced · All local changes synced"
                                    }
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                        color = colors.onSurfaceVariant,
                                    )
                                    val syncError = syncState.lastError?.let { SyncErrorSanitizer.sanitize(it) }
                                    val deferredWarning = if (!syncState.isSyncing && syncState.deferredCount > 0) {
                                        syncState.deferredSummary
                                            ?: "${syncState.deferredCount} row skipped (missing parent)"
                                    } else null
                                    val bannerMessage = syncError?.takeIf { it.isNotBlank() } ?: deferredWarning
                                    if (!bannerMessage.isNullOrBlank()) {
                                        val isErrorBanner = !syncError.isNullOrBlank()
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isErrorBanner) colors.errorContainer else colors.secondaryContainer,
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.WarningAmber,
                                                    contentDescription = null,
                                                    tint = if (isErrorBanner) colors.onErrorContainer else colors.onSecondaryContainer,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Text(
                                                    text = bannerMessage,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (isErrorBanner) colors.onErrorContainer else colors.onSecondaryContainer,
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        val syncNowInteraction = remember { MutableInteractionSource() }
                                        Surface(
                                            onClick = {
                                                haptics.click()
                                                viewModel.syncNow()
                                            },
                                            enabled = !uiState.isSigningOut && !syncState.isSyncing,
                                            interactionSource = syncNowInteraction,
                                            shape = RoundedCornerShape(20.dp),
                                            color = colors.primaryContainer,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 42.dp)
                                                .pressScale(syncNowInteraction, targetScale = SpendTrackMotion.ScaleButton),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center,
                                            ) {
                                                if (syncState.isSyncing) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(16.dp),
                                                        strokeWidth = 2.dp,
                                                        color = colors.onPrimaryContainer,
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                }
                                                Text(
                                                    text = if (syncState.isSyncing) "Syncing…" else "Sync Now",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colors.onPrimaryContainer,
                                                )
                                            }
                                        }

                                        OutlinedButton(
                                            enabled = !uiState.isSigningOut && !syncState.isSyncing,
                                            onClick = {
                                                haptics.click()
                                                showSignOutDialog = true
                                            },
                                            shapes = ButtonDefaults.shapes(),
                                        ) {
                                            Text("Sign Out")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Security & Privacy Grouped Card
        item {
            ExpressiveSettingsSectionHeader(
                text = "Security & Privacy",
                modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 0.dp),
            )
        }
        item {
            ExpressiveSettingsGroupCard {
                ExpressiveSettingsRow(
                    title = "Biometric Authentication",
                    sub = "Require biometrics to open SpendWise",
                    icon = Icons.Outlined.Fingerprint,
                    iconContainerColor = colors.secondaryContainer,
                    iconTintColor = colors.onSecondaryContainer,
                    shape = expressiveSegmentShape(0, 2),
                    trailing = {
                        ExpressiveSwitch(
                            checked = biometricEnabled,
                            onCheckedChange = onBiometricPreferenceChange,
                        )
                    },
                    onClick = {
                        haptics.selection()
                        onBiometricPreferenceChange(!biometricEnabled)
                    },
                )
                val autoDraftSub = when {
                    !uiState.notificationAccessGranted -> "Notification Access: Not Granted · Tap to enable"
                    !uiState.autoDraftEnabled -> "Notification Access: Granted · Capture paused"
                    uiState.pendingDraftCount > 0 -> "Notification Access: Granted · ${uiState.pendingDraftCount} pending drafts"
                    else -> "Notification Access: Granted · Offline UPI & bank alerts"
                }
                ExpressiveSettingsRow(
                    title = "Notification Auto-Draft",
                    sub = autoDraftSub,
                    icon = Icons.Outlined.NotificationsActive,
                    iconContainerColor = if (uiState.notificationAccessGranted) colors.tertiaryContainer else colors.errorContainer,
                    iconTintColor = if (uiState.notificationAccessGranted) colors.onTertiaryContainer else colors.onErrorContainer,
                    shape = expressiveSegmentShape(1, 2),
                    trailing = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (uiState.notificationAccessGranted) colors.primaryContainer else colors.errorContainer,
                            ) {
                                Text(
                                    text = if (uiState.notificationAccessGranted) "Granted" else "Not Granted",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (uiState.notificationAccessGranted) colors.onPrimaryContainer else colors.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = colors.onSurfaceVariant,
                            )
                        }
                    },
                    onClick = {
                        haptics.click()
                        onOpenAutoDraft()
                    },
                )
            }
        }

        // Data Card reusing ExpressiveSplitActionBar
        item {
            ExpressiveSettingsSectionHeader(
                text = "Data",
                modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 0.dp),
            )
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = colors.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .background(colors.primaryContainer, RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Storage,
                                contentDescription = null,
                                tint = colors.onPrimaryContainer,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Data & Backups",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                            )
                            Text(
                                text = "PDF statement import & portable JSON backups",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }

                    ExpressiveSplitActionBar(
                        leadingLabel = "Import",
                        leadingIcon = Icons.Default.FileOpen,
                        onLeadingClick = onImportStatement,
                        trailingLabel = "Backup and Restore",
                        trailingIcon = Icons.Default.ChevronRight,
                        trailingContentDescription = "Open Data & backup",
                        onTrailingClick = onOpenData,
                    )
                }
            }
        }
    }

    // Edit Profile ModalBottomSheet
    if (showEditSheet) {
        val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
        ModalBottomSheet(
            onDismissRequest = { if (!uiState.isSavingProfile) showEditSheet = false },
            sheetState = sheetState,
            containerColor = colors.surfaceContainerHigh,
            shape = MaterialTheme.shapes.extraExtraLarge,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Edit Profile",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (authState is CloudAuthState.SignedIn) {
                                "Saved locally and synced to your account metadata"
                            } else {
                                "Stored privately on this device"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = { if (!uiState.isSavingProfile) showEditSheet = false },
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                ExpressiveAuthTextField(
                    value = editNameInput,
                    onValueChange = { editNameInput = it.take(60) },
                    label = "Display name",
                    placeholder = "e.g. Kartik",
                    leadingIcon = Icons.Outlined.Person,
                    enabled = !uiState.isSavingProfile,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            haptics.confirm()
                            viewModel.saveDisplayName(editNameInput)
                            showEditSheet = false
                        },
                    ),
                )

                Button(
                    onClick = {
                        haptics.confirm()
                        viewModel.saveDisplayName(editNameInput)
                        showEditSheet = false
                    },
                    enabled = !uiState.isSavingProfile,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    Text(
                        text = "Save",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    // Sign Out Confirmation AlertDialog
    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { if (!uiState.isSigningOut) showSignOutDialog = false },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = colors.surfaceContainerHigh,
            title = {
                Text("Sign out of Cloud Sync?", style = MaterialTheme.typography.titleLarge)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Your accounts, transactions, budgets, loans, and settings remain untouched on this device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                    if (syncState.pendingCount > 0) {
                        Text(
                            text = "${syncState.pendingCount} pending local change(s) will stay safely in your local database until you sign in again.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.primary,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptics.click()
                        viewModel.signOut()
                        showSignOutDialog = false
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.error,
                        contentColor = colors.onError,
                    ),
                ) {
                    Text("Sign Out")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSignOutDialog = false },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun ProfileBentoTile(
    title: String,
    valueText: String,
    subtitle: String,
    icon: ImageVector,
    iconContainerColor: androidx.compose.ui.graphics.Color,
    iconTintColor: androidx.compose.ui.graphics.Color,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier
            .then(
                if (onClick != null) {
                    Modifier
                        .pressScale(interactionSource, targetScale = 0.98f)
                        .clip(shape)
                        .clickable(interactionSource = interactionSource, indication = LocalIndication.current, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        shape = shape,
        color = colors.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .background(iconContainerColor, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTintColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.titleLarge.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
