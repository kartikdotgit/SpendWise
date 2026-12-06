package com.spendtrack.app.sync.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.remote.CloudAuthManager
import com.spendtrack.app.sync.remote.CloudAuthResult
import com.spendtrack.app.sync.remote.CloudAuthState
import com.spendtrack.app.sync.remote.SyncErrorSanitizer
import com.spendtrack.app.sync.worker.SyncUiState
import com.spendtrack.app.sync.worker.WorkManagerSyncCoordinator
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveCountBadge
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CloudSyncSettingsSection(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()

    val database = remember(context) { DatabaseProvider.get(context.applicationContext) }
    val authManager = remember(context, database) {
        CloudAuthManager(context.applicationContext, database)
    }
    val authState by authManager.authState.collectAsState()
    val syncUiState by remember(context, database) {
        WorkManagerSyncCoordinator.observeUiState(context.applicationContext, database)
    }.collectAsState(initial = SyncUiState())

    LaunchedEffect(authManager) {
        authManager.refreshState()
    }

    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var isCreateAccount by rememberSaveable { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    val toggleChecked = authState is CloudAuthState.SignedOut || authState is CloudAuthState.SignedIn
    val canToggle = authState !is CloudAuthState.Unconfigured && !isBusy

    Surface(
        modifier = modifier.fillMaxWidth(),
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
                val (icon, iconContainer, iconTint) = when (authState) {
                    is CloudAuthState.SignedIn -> Triple(
                        Icons.Outlined.CloudDone,
                        colors.primaryContainer,
                        colors.onPrimaryContainer,
                    )
                    is CloudAuthState.CrossAccountConflict -> Triple(
                        Icons.Outlined.WarningAmber,
                        colors.errorContainer,
                        colors.onErrorContainer,
                    )
                    CloudAuthState.Unconfigured, CloudAuthState.Disabled -> Triple(
                        Icons.Outlined.CloudOff,
                        colors.surfaceContainerHighest,
                        colors.onSurfaceVariant,
                    )
                    CloudAuthState.SignedOut -> Triple(
                        Icons.Outlined.CloudSync,
                        colors.secondaryContainer,
                        colors.onSecondaryContainer,
                    )
                }

                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .background(iconContainer, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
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

                val thumbScale by animateFloatAsState(
                    targetValue = if (toggleChecked) 1f else 0.92f,
                    animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "CloudSyncThumbScale",
                )
                Switch(
                    checked = toggleChecked,
                    enabled = canToggle,
                    onCheckedChange = { checked ->
                        haptics.selection()
                        feedbackMessage = null
                        scope.launch {
                            authManager.setCloudSyncEnabled(checked)
                        }
                    },
                    thumbContent = {
                        Icon(
                            imageVector = if (toggleChecked) Icons.Default.Check else Icons.Default.Close,
                            contentDescription = null,
                            modifier = Modifier
                                .size(SwitchDefaults.IconSize)
                                .graphicsLayer {
                                    scaleX = thumbScale
                                    scaleY = thumbScale
                                },
                        )
                    },
                )
            }

            when (val state = authState) {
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

                CloudAuthState.Disabled -> Unit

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
                                text = "This device previously synced with another user (${state.previousUserId.take(8)}…). Sign in with the original account to avoid merging separate ledgers.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onErrorContainer,
                            )
                            TextButton(
                                onClick = {
                                    haptics.click()
                                    authManager.dismissConflictWarning()
                                },
                            ) {
                                Text("Dismiss", color = colors.onErrorContainer)
                            }
                        }
                    }
                }

                CloudAuthState.SignedOut -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it; feedbackMessage = null },
                            label = { Text("Email") },
                            singleLine = true,
                            enabled = !isBusy,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next,
                            ),
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = colors.surfaceContainer,
                                unfocusedContainerColor = colors.surfaceContainer,
                                focusedBorderColor = colors.primary,
                                unfocusedBorderColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it; feedbackMessage = null },
                            label = { Text("Password") },
                            singleLine = true,
                            enabled = !isBusy,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done,
                            ),
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = colors.surfaceContainer,
                                unfocusedContainerColor = colors.surfaceContainer,
                                focusedBorderColor = colors.primary,
                                unfocusedBorderColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        if (!feedbackMessage.isNullOrBlank()) {
                            Text(
                                text = feedbackMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.error,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val submitInteraction = remember { MutableInteractionSource() }
                            Surface(
                                onClick = {
                                    if (email.isBlank() || password.length < 6) {
                                        feedbackMessage = "Enter a valid email and a password of at least 6 characters."
                                        return@Surface
                                    }
                                    haptics.click()
                                    isBusy = true
                                    feedbackMessage = null
                                    scope.launch {
                                        val result = if (isCreateAccount) {
                                            authManager.signUp(email, password)
                                        } else {
                                            authManager.signIn(email, password)
                                        }
                                        isBusy = false
                                        when (result) {
                                            is CloudAuthResult.Authenticated -> {
                                                password = ""
                                            }
                                            is CloudAuthResult.CrossAccountBlocked -> {
                                                password = ""
                                            }
                                            is CloudAuthResult.Error -> {
                                                feedbackMessage = result.message
                                            }
                                        }
                                    }
                                },
                                enabled = !isBusy,
                                interactionSource = submitInteraction,
                                shape = RoundedCornerShape(20.dp),
                                color = colors.primaryContainer,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .pressScale(submitInteraction, targetScale = SpendTrackMotion.ScaleButton),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    if (isBusy) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = colors.onPrimaryContainer,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text(
                                        text = if (isCreateAccount) "Create Account" else "Sign In",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onPrimaryContainer,
                                    )
                                }
                            }

                            TextButton(
                                enabled = !isBusy,
                                onClick = {
                                    haptics.selection()
                                    isCreateAccount = !isCreateAccount
                                    feedbackMessage = null
                                },
                            ) {
                                Text(if (isCreateAccount) "Use Sign In" else "Create Account")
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
                                    text = state.email ?: state.userId,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                val badgeText = when {
                                    syncUiState.isSyncing -> "Syncing..."
                                    syncUiState.pendingCount > 0 -> "${syncUiState.pendingCount} pending"
                                    else -> "Up to date"
                                }
                                ExpressiveCountBadge(badgeText)
                            }
                            val relativeLastSynced = formatRelativeSyncTime(syncUiState.lastSyncedAtEpochMs)
                            val statusText = when {
                                syncUiState.isSyncing -> "Syncing changes with Supabase..."
                                syncUiState.pendingCount > 0 ->
                                    "Last synced: $relativeLastSynced • ${syncUiState.pendingCount} pending"
                                else -> "Last synced: $relativeLastSynced • All local changes synced"
                            }
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                            val syncError = syncUiState.lastError?.let { SyncErrorSanitizer.sanitize(it) }
                            val deferredWarning = if (!syncUiState.isSyncing && syncUiState.deferredCount > 0) {
                                syncUiState.deferredSummary
                                    ?: "${syncUiState.deferredCount} row skipped (missing parent)"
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
                                        SyncCoordinatorProvider.get().ensurePeriodicScheduled()
                                        SyncCoordinatorProvider.get().requestImmediateSync()
                                    },
                                    enabled = !isBusy && !syncUiState.isSyncing,
                                    interactionSource = syncNowInteraction,
                                    shape = RoundedCornerShape(20.dp),
                                    color = colors.primaryContainer,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 40.dp)
                                        .pressScale(syncNowInteraction, targetScale = SpendTrackMotion.ScaleButton),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        if (syncUiState.isSyncing) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = colors.onPrimaryContainer,
                                            )
                                            Spacer(Modifier.width(8.dp))
                                        }
                                        Text(
                                            text = if (syncUiState.isSyncing) "Syncing..." else "Sync Now",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.onPrimaryContainer,
                                        )
                                    }
                                }

                                OutlinedButton(
                                    enabled = !isBusy && !syncUiState.isSyncing,
                                    onClick = {
                                        haptics.click()
                                        isBusy = true
                                        scope.launch {
                                            authManager.signOut()
                                            isBusy = false
                                        }
                                    },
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

internal fun formatRelativeSyncTime(
    lastSyncedAtEpochMs: Long?,
    nowEpochMs: Long = System.currentTimeMillis(),
): String {
    if (lastSyncedAtEpochMs == null || lastSyncedAtEpochMs <= 0L) return "Not synced yet"
    val diffMs = (nowEpochMs - lastSyncedAtEpochMs).coerceAtLeast(0L)
    return when {
        diffMs < 60_000L -> "Just now"
        diffMs < 3_600_000L -> "${diffMs / 60_000L}m ago"
        diffMs < 86_400_000L -> "${diffMs / 3_600_000L}h ago"
        else -> "${diffMs / 86_400_000L}d ago"
    }
}
