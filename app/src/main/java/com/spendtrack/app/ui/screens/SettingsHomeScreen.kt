package com.spendtrack.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.notifications.NotificationAutoDraftPreferences
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.remote.CloudAuthManagerProvider
import com.spendtrack.app.sync.remote.CloudAuthState
import com.spendtrack.app.sync.worker.SyncUiState
import com.spendtrack.app.sync.worker.WorkManagerSyncCoordinator
import com.spendtrack.app.ui.theme.SpendTrackThemeTokens
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveCountBadge
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveSettingsGroupCard
import com.spendtrack.app.ui.components.ExpressiveSettingsRow
import com.spendtrack.app.ui.components.ExpressiveSettingsSectionHeader
import com.spendtrack.app.ui.components.ExpressiveSplitActionBar
import com.spendtrack.app.ui.components.ExpressiveSwitch
import com.spendtrack.app.ui.components.expressiveSegmentShape
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.theme.AppThemeMode

private enum class SettingsFilterChip(val label: String) {
    ALL("All"),
    MONEY("Money"),
    PREFERENCES("Preferences"),
    DATA("Data"),
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsSculptedHeroTile(
    title: String,
    subtitle: String,
    count: Int,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    subtitleColor: Color,
    iconContainerColor: Color,
    iconTintColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberSpendTrackHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val tileShape = RoundedCornerShape(24.dp)
    Surface(
        modifier = modifier
            .pressScale(interactionSource, targetScale = 0.98f)
            .clip(tileShape)
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current) {
                haptics.click()
                onClick()
            },
        shape = tileShape,
        color = containerColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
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
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp, lineHeight = 36.sp).tabular(),
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
            }
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsFixedDepositBanner(
    activeFdCount: Int,
    onClick: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val bannerShape = RoundedCornerShape(24.dp)
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleRow)
            .clip(bannerShape)
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current) {
                haptics.click()
                onClick()
            },
        shape = bannerShape,
        color = colors.tertiaryContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(colors.onTertiaryContainer.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Savings,
                    contentDescription = null,
                    tint = colors.onTertiaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Fixed Deposits",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onTertiaryContainer
                )
                Text(
                    text = "Track maturity & interest yield",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onTertiaryContainer.copy(alpha = 0.8f)
                )
            }
            Surface(
                shape = CircleShape,
                color = colors.onTertiaryContainer.copy(alpha = 0.14f)
            ) {
                Text(
                    text = "$activeFdCount",
                    style = MaterialTheme.typography.labelLarge.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = colors.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsUtilityTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconContainerColor: Color,
    iconTintColor: Color,
    badgeText: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberSpendTrackHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val utilityShape = RoundedCornerShape(22.dp)
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .pressScale(interactionSource, targetScale = 0.98f)
            .clip(utilityShape)
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current) {
                haptics.click()
                onClick()
            },
        shape = utilityShape,
        color = colors.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .background(iconContainerColor, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTintColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (badgeText != null) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceContainerHigh
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            maxLines = 1
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun Settings(
    accounts: Int,
    categories: Int,
    activeFdCount: Int,
    activeRecurringCount: Int,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onAccounts: () -> Unit,
    onCategories: () -> Unit,
    onFixedDeposits: () -> Unit,
    onRecurring: () -> Unit,
    onBudgets: () -> Unit,
    onData: () -> Unit,
    onDataHealthAudit: () -> Unit = onData,
    onImportStatement: () -> Unit = onData,
    onReminders: () -> Unit,
    onAppearance: () -> Unit,
    onAbout: () -> Unit,
    onSharedExpenses: () -> Unit,
    biometricEnabled: Boolean,
    onBiometricPreferenceChange: (Boolean) -> Unit,
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    trueBlack: Boolean = false,
    pendingDraftCount: Int = 0,
    onNotificationAutoDraft: () -> Unit = {},
    onProfile: () -> Unit = {},
    onOpenLogin: () -> Unit = {},
    onOpenSignUp: () -> Unit = {},
    showBackButton: Boolean = true,
) {
    val haptics = rememberSpendTrackHaptics()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val userProfile by UserProfilePreferences.observe(context).collectAsStateWithLifecycle()
    val authManager = remember(context) { CloudAuthManagerProvider.get(context.applicationContext) }
    val authState by authManager.authState.collectAsStateWithLifecycle()
    val syncUiState by remember(context) {
        val appCtx = context.applicationContext
        WorkManagerSyncCoordinator.observeUiState(appCtx, DatabaseProvider.get(appCtx))
    }.collectAsStateWithLifecycle(initialValue = SyncUiState())
    LaunchedEffect(authManager) {
        authManager.refreshState()
    }
    var hasNotificationAccess by remember {
        mutableStateOf(NotificationAutoDraftPreferences.isNotificationAccessGranted(context))
    }
    var autoDraftEnabled by remember {
        mutableStateOf(NotificationAutoDraftPreferences.isAutoDraftEnabled(context))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationAccess = NotificationAutoDraftPreferences.isNotificationAccessGranted(context)
                autoDraftEnabled = NotificationAutoDraftPreferences.isAutoDraftEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val appVersion = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
            .getOrDefault("")
    }
    var searchQuery by remember { mutableStateOf("") }
    var selectedChip by rememberSaveable { mutableStateOf(SettingsFilterChip.ALL) }
    val reducedMotion = rememberReducedMotionEnabled()

    data class MoneyUtilitySpec(
        val title: String,
        val sub: String,
        val icon: ImageVector,
        val iconContainerColor: Color,
        val iconTintColor: Color,
        val badgeText: String? = null,
        val onClick: () -> Unit,
    )

    data class PreferenceSpec(
        val title: String,
        val sub: String,
        val icon: ImageVector,
        val iconContainerColor: Color,
        val iconTintColor: Color,
        val trailing: (@Composable () -> Unit)? = null,
        val onClick: () -> Unit,
    )

    val colors = MaterialTheme.colorScheme
    val query = searchQuery.trim().lowercase()
    val effectiveChip = if (query.isNotEmpty()) SettingsFilterChip.ALL else selectedChip

    fun matches(title: String, sub: String): Boolean {
        if (query.isEmpty()) return true
        return title.lowercase().contains(query) || sub.lowercase().contains(query)
    }

    val showAccountsHero = matches("Accounts", "Bank accounts, wallets & cards")
    val showCategoriesHero = matches("Categories", "Expense & income labels")
    val showFdBanner = matches("Fixed Deposits", "Track maturity & interest yield")

    val utilityItems = listOf(
        MoneyUtilitySpec(
            title = "Shared Expenses",
            sub = "Participants for splits",
            icon = Icons.Outlined.People,
            iconContainerColor = colors.tertiaryContainer,
            iconTintColor = colors.onTertiaryContainer,
            onClick = { haptics.click(); onSharedExpenses() }
        ),
        MoneyUtilitySpec(
            title = "Budget",
            sub = "Monthly spending limits",
            icon = Icons.Outlined.PieChart,
            iconContainerColor = colors.secondaryContainer,
            iconTintColor = colors.onSecondaryContainer,
            onClick = { haptics.click(); onBudgets() }
        ),
        MoneyUtilitySpec(
            title = "Recurring Transactions",
            sub = "Schedules & EMIs",
            icon = Icons.Outlined.Repeat,
            iconContainerColor = colors.primaryContainer,
            iconTintColor = colors.onPrimaryContainer,
            badgeText = "$activeRecurringCount",
            onClick = { haptics.click(); onRecurring() }
        ),
        MoneyUtilitySpec(
            title = "Alerts and Reminders",
            sub = "Card bills & loan alerts",
            icon = Icons.Outlined.Notifications,
            iconContainerColor = colors.tertiaryContainer,
            iconTintColor = colors.onTertiaryContainer,
            onClick = { haptics.click(); onReminders() }
        ),
    ).filter { matches(it.title, it.sub) }

    val activeThemeLabel = when {
        themeMode == AppThemeMode.DARK && trueBlack -> "True Black"
        themeMode == AppThemeMode.DARK -> "Dark"
        themeMode == AppThemeMode.LIGHT -> "Light"
        else -> "System"
    }

    val preferenceItems = listOf(
        PreferenceSpec(
            title = "Appearance",
            sub = "Theme, true black & nav bar",
            icon = Icons.Outlined.Palette,
            iconContainerColor = colors.primaryContainer,
            iconTintColor = colors.onPrimaryContainer,
            trailing = {
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(colors.primary)
                        )
                        Text(
                            text = activeThemeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
            },
            onClick = { haptics.click(); onAppearance() }
        ),
        PreferenceSpec(
            title = "Notification Auto-Draft",
            sub = when {
                !hasNotificationAccess -> "Notification Access: Not Granted · Tap to enable"
                !autoDraftEnabled -> "Notification Access: Granted · Capture paused"
                pendingDraftCount > 0 -> "Notification Access: Granted · $pendingDraftCount pending drafts"
                else -> "Notification Access: Granted · Offline UPI & bank alerts"
            },
            icon = Icons.Outlined.NotificationsActive,
            iconContainerColor = if (hasNotificationAccess) colors.tertiaryContainer else colors.errorContainer,
            iconTintColor = if (hasNotificationAccess) colors.onTertiaryContainer else colors.onErrorContainer,
            trailing = {
                Surface(
                    shape = CircleShape,
                    color = if (hasNotificationAccess) colors.primaryContainer else colors.errorContainer
                ) {
                    Text(
                        text = if (hasNotificationAccess) "Granted" else "Not Granted",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasNotificationAccess) colors.onPrimaryContainer else colors.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            },
            onClick = { haptics.click(); onNotificationAutoDraft() }
        ),
        PreferenceSpec(
            title = "Biometric Authentication",
            sub = "Require biometrics to open SpendWise",
            icon = Icons.Outlined.Fingerprint,
            iconContainerColor = colors.secondaryContainer,
            iconTintColor = colors.onSecondaryContainer,
            trailing = {
                ExpressiveSwitch(
                    checked = biometricEnabled,
                    onCheckedChange = onBiometricPreferenceChange,
                )
            },
            onClick = { haptics.selection(); onBiometricPreferenceChange(!biometricEnabled) }
        ),
    ).filter { matches(it.title, it.sub) }

    val showProfileCard = matches("Profile & Sync", "Account identity display name cloud sync offline email sign in")
    val showDataCard = matches("Data", "Statement import, backup & restore Import Backup and Restore")
    val showDataHealthCard = matches("Data Health & Balance Audit", "Ledger balance daily interest category direction orphan repair")
    val showAboutCard = matches("About", "App version, links & release info")

    val hasMoneyContent = (effectiveChip == SettingsFilterChip.ALL || effectiveChip == SettingsFilterChip.MONEY) &&
        (showAccountsHero || showCategoriesHero || showFdBanner || utilityItems.isNotEmpty())
    val hasPreferencesContent = (effectiveChip == SettingsFilterChip.ALL || effectiveChip == SettingsFilterChip.PREFERENCES) &&
        preferenceItems.isNotEmpty()
    val hasAdvancedContent = (effectiveChip == SettingsFilterChip.ALL || effectiveChip == SettingsFilterChip.DATA) &&
        (showDataCard || showDataHealthCard || showAboutCard)

    LazyColumn(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Settings",
                subtitle = "Workspace & preferences",
                titleStyle = MaterialTheme.typography.headlineMedium,
                subtitleMaxLines = 2,
                onBack = if (showBackButton) onBack else null,
                trailingContent = {
                    val helpInteraction = remember { MutableInteractionSource() }
                    FilledTonalIconButton(
                        onClick = { haptics.click(); onAbout() },
                        shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = colors.surfaceContainerHigh,
                            contentColor = colors.onSurface
                        ),
                        interactionSource = helpInteraction,
                        modifier = Modifier
                            .size(44.dp)
                            .pressScale(helpInteraction, targetScale = SpendTrackMotion.ScaleIcon)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                            contentDescription = "Help",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                },
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }

        // Pill Search Bar + Filter Chip Rail
        item {
            Column(
                modifier = Modifier.animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            "Search settings",
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = "Search",
                            tint = colors.onSurfaceVariant
                        )
                    },
                    trailingIcon = {
                        AnimatedVisibility(
                            visible = searchQuery.isNotEmpty(),
                            enter = if (reducedMotion) {
                                fadeIn(tween(120, easing = SpendTrackMotion.EaseOut))
                            } else {
                                fadeIn(tween(120, easing = SpendTrackMotion.EaseOut)) +
                                    scaleIn(initialScale = 0.92f, animationSpec = tween(120, easing = SpendTrackMotion.EaseOut))
                            },
                            exit = if (reducedMotion) {
                                fadeOut(tween(100, easing = SpendTrackMotion.EaseOut))
                            } else {
                                fadeOut(tween(100, easing = SpendTrackMotion.EaseOut)) +
                                    scaleOut(targetScale = 0.92f, animationSpec = tween(100, easing = SpendTrackMotion.EaseOut))
                            }
                        ) {
                            IconButton(onClick = { haptics.click(); searchQuery = "" }) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Clear",
                                    tint = colors.onSurfaceVariant
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surfaceContainer,
                        unfocusedContainerColor = colors.surfaceContainer,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                    )
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(SettingsFilterChip.entries, key = { it.name }) { chip ->
                        val isSelected = selectedChip == chip && query.isEmpty()
                        val chipCornerRadius by animateDpAsState(
                            targetValue = if (isSelected) 24.dp else 12.dp,
                            animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
                            label = "SettingsFilterChipRadius"
                        )
                        val chipContainerColor by animateColorAsState(
                            targetValue = if (isSelected) colors.primaryContainer else colors.surfaceContainerLow,
                            animationSpec = if (reducedMotion) snap() else tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
                            label = "SettingsFilterChipColor"
                        )
                        val chipShape = RoundedCornerShape(chipCornerRadius)
                        val chipInteraction = remember { MutableInteractionSource() }
                        Surface(
                            modifier = Modifier
                                .pressScale(chipInteraction, targetScale = SpendTrackMotion.ScaleButton)
                                .clip(chipShape)
                                .clickable(interactionSource = chipInteraction, indication = LocalIndication.current) {
                                    haptics.selection()
                                    selectedChip = chip
                                    if (query.isNotEmpty()) searchQuery = ""
                                },
                            shape = chipShape,
                            color = chipContainerColor
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = colors.onPrimaryContainer,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                Text(
                                    text = chip.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!(effectiveChip == SettingsFilterChip.ALL && showProfileCard) &&
            !hasMoneyContent && !hasPreferencesContent && !hasAdvancedContent
        ) {
            item {
                ExpressiveEmptyStateCard(
                    title = "No settings found",
                    message = "Nothing matched \"$searchQuery\". Try another keyword.",
                    icon = Icons.Default.Search,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
        } else {
            if (effectiveChip == SettingsFilterChip.ALL && showProfileCard) {
                item {
                    val signedInEmail = (authState as? CloudAuthState.SignedIn)?.email
                    val initials = UserProfilePreferences.initialsFor(userProfile.displayName, signedInEmail)
                    val semanticColors = SpendTrackThemeTokens.semanticColors
                    val (statusLabel, statusContainerColor, statusContentColor) = when (authState) {
                        is CloudAuthState.SignedIn -> Triple(
                            "Cloud Sync On",
                            semanticColors.positive.copy(alpha = 0.14f),
                            semanticColors.positive,
                        )
                        is CloudAuthState.CrossAccountConflict -> Triple(
                            "Sync Paused",
                            colors.errorContainer,
                            colors.onErrorContainer,
                        )
                        CloudAuthState.SignedOut,
                        CloudAuthState.Disabled,
                        CloudAuthState.Unconfigured -> Triple(
                            "Offline-first",
                            colors.surfaceContainerHighest,
                            colors.onSurfaceVariant,
                        )
                    }
                    val metaText = when (authState) {
                        is CloudAuthState.SignedIn -> when {
                            syncUiState.isSyncing -> "· Syncing…"
                            syncUiState.pendingCount > 0 -> "· ${syncUiState.pendingCount} pending"
                            else -> "· Just now"
                        }
                        is CloudAuthState.CrossAccountConflict -> "· Action needed"
                        CloudAuthState.SignedOut,
                        CloudAuthState.Disabled,
                        CloudAuthState.Unconfigured -> "· Raw PDFs on-device"
                    }
                    val profileInteraction = remember { MutableInteractionSource() }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .pressScale(profileInteraction, targetScale = SpendTrackMotion.ScaleRow)
                            .clip(RoundedCornerShape(24.dp))
                            .clickable(interactionSource = profileInteraction, indication = LocalIndication.current) {
                                haptics.click()
                                onProfile()
                            },
                        shape = RoundedCornerShape(24.dp),
                        color = colors.primaryContainer,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            // Tier 1 — Identity Header
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.size(48.dp),
                                    shape = MaterialShapes.Cookie12Sided.toShape(),
                                    color = colors.onPrimaryContainer.copy(alpha = 0.14f),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = initials,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.onPrimaryContainer,
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = userProfile.resolvedDisplayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = signedInEmail ?: "Offline-first on this device",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onPrimaryContainer.copy(alpha = 0.82f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Surface(
                                    modifier = Modifier.size(32.dp),
                                    shape = CircleShape,
                                    color = colors.onPrimaryContainer.copy(alpha = 0.14f),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = "Open Profile",
                                            tint = colors.onPrimaryContainer,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }

                            // Tier 2 — Integrated Sync & Action Strip
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 6.dp, end = 6.dp, bottom = 6.dp),
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceContainerHigh,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = statusContainerColor,
                                        ) {
                                            Text(
                                                text = statusLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = statusContentColor,
                                                maxLines = 1,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            )
                                        }
                                        Text(
                                            text = metaText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    when (authState) {
                                        is CloudAuthState.SignedIn -> {
                                            Surface(
                                                onClick = {
                                                    if (!syncUiState.isSyncing) {
                                                        haptics.click()
                                                        SyncCoordinatorProvider.get().requestImmediateSync()
                                                    }
                                                },
                                                enabled = !syncUiState.isSyncing,
                                                shape = CircleShape,
                                                color = colors.primaryContainer,
                                                modifier = Modifier.height(32.dp),
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    if (syncUiState.isSyncing) {
                                                        CircularProgressIndicator(
                                                            modifier = Modifier.size(14.dp),
                                                            strokeWidth = 2.dp,
                                                            color = colors.onPrimaryContainer,
                                                        )
                                                    } else {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Sync,
                                                            contentDescription = null,
                                                            tint = colors.onPrimaryContainer,
                                                            modifier = Modifier.size(15.dp),
                                                        )
                                                    }
                                                    Text(
                                                        text = if (syncUiState.isSyncing) "Syncing" else "Sync",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = colors.onPrimaryContainer,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                        CloudAuthState.SignedOut,
                                        CloudAuthState.Disabled -> {
                                            Surface(
                                                onClick = {
                                                    haptics.click()
                                                    onOpenLogin()
                                                },
                                                shape = CircleShape,
                                                color = colors.primaryContainer,
                                                modifier = Modifier.height(32.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier.padding(horizontal = 12.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        text = "Log In",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = colors.onPrimaryContainer,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                        CloudAuthState.Unconfigured,
                                        is CloudAuthState.CrossAccountConflict -> {
                                            Surface(
                                                onClick = {
                                                    haptics.click()
                                                    onProfile()
                                                },
                                                shape = CircleShape,
                                                color = colors.surfaceContainerHighest,
                                                modifier = Modifier.height(32.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier.padding(horizontal = 12.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        text = "Profile",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = colors.onSurface,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (hasMoneyContent) {
                item { ExpressiveSettingsSectionHeader("Money") }
                if (showAccountsHero || showCategoriesHero) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (showAccountsHero) {
                                SettingsSculptedHeroTile(
                                    title = "Accounts",
                                    subtitle = "Bank accounts, wallets & cards",
                                    count = accounts,
                                    icon = Icons.Outlined.AccountBalanceWallet,
                                    containerColor = colors.primaryContainer,
                                    contentColor = colors.onPrimaryContainer,
                                    subtitleColor = colors.onPrimaryContainer.copy(alpha = 0.8f),
                                    iconContainerColor = colors.onPrimaryContainer.copy(alpha = 0.12f),
                                    iconTintColor = colors.onPrimaryContainer,
                                    onClick = onAccounts,
                                    modifier = Modifier
                                        .weight(1.1f)
                                        .fillMaxHeight()
                                )
                            }
                            if (showCategoriesHero) {
                                SettingsSculptedHeroTile(
                                    title = "Categories",
                                    subtitle = "Expense & income labels",
                                    count = categories,
                                    icon = Icons.Outlined.Category,
                                    containerColor = colors.surfaceContainerHigh,
                                    contentColor = colors.onSurface,
                                    subtitleColor = colors.onSurfaceVariant,
                                    iconContainerColor = colors.secondaryContainer,
                                    iconTintColor = colors.onSecondaryContainer,
                                    onClick = onCategories,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                        }
                    }
                }
                if (showFdBanner) {
                    item {
                        SettingsFixedDepositBanner(
                            activeFdCount = activeFdCount,
                            onClick = onFixedDeposits
                        )
                    }
                }
                utilityItems.chunked(2).forEach { rowItems ->
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowItems.forEach { util ->
                                SettingsUtilityTile(
                                    title = util.title,
                                    subtitle = util.sub,
                                    icon = util.icon,
                                    iconContainerColor = util.iconContainerColor,
                                    iconTintColor = util.iconTintColor,
                                    badgeText = util.badgeText,
                                    onClick = util.onClick,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                            if (rowItems.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            if (hasPreferencesContent) {
                item { ExpressiveSettingsSectionHeader("Preferences") }
                item {
                    ExpressiveSettingsGroupCard(
                        modifier = Modifier.animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion))
                    ) {
                        preferenceItems.forEachIndexed { index, item ->
                            ExpressiveSettingsRow(
                                title = item.title,
                                sub = item.sub,
                                icon = item.icon,
                                iconContainerColor = item.iconContainerColor,
                                iconTintColor = item.iconTintColor,
                                shape = expressiveSegmentShape(index, preferenceItems.size),
                                trailing = item.trailing,
                                onClick = item.onClick
                            )
                        }
                    }
                }
            }

            if (hasAdvancedContent) {
                item { ExpressiveSettingsSectionHeader("Advanced") }
                if (showDataCard) {
                    item {
                        val cardInteraction = remember { MutableInteractionSource() }
                        val dataShape = RoundedCornerShape(24.dp)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pressScale(cardInteraction, targetScale = SpendTrackMotion.ScaleRow)
                                .clip(dataShape)
                                .clickable(interactionSource = cardInteraction, indication = LocalIndication.current) {
                                    haptics.click()
                                    onData()
                                },
                            shape = dataShape,
                            color = colors.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion))
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .background(colors.primaryContainer, RoundedCornerShape(14.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Storage,
                                            contentDescription = null,
                                            tint = colors.onPrimaryContainer,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "Data",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.onSurface
                                        )
                                        Text(
                                            text = "Statement import, backup & restore",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant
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
                                    onTrailingClick = onData,
                                )
                            }
                        }
                    }
                }
                if (showDataHealthCard) {
                    item {
                        ExpressiveSettingsRow(
                            title = "Data Health & Balance Audit",
                            sub = "Verify balances, interest gaps, categories & orphans",
                            icon = Icons.Outlined.HealthAndSafety,
                            iconContainerColor = colors.tertiaryContainer,
                            iconTintColor = colors.onTertiaryContainer,
                            shape = RoundedCornerShape(24.dp),
                            containerColor = colors.surfaceContainerLow,
                            onClick = { haptics.click(); onDataHealthAudit() }
                        )
                    }
                }
                if (showAboutCard) {
                    item {
                        ExpressiveSettingsRow(
                            title = "About",
                            sub = "App version, links & release info",
                            icon = Icons.Outlined.Info,
                            iconContainerColor = colors.surfaceContainerHighest,
                            iconTintColor = colors.onSurfaceVariant,
                            shape = RoundedCornerShape(24.dp),
                            containerColor = colors.surfaceContainerLow,
                            trailing = if (appVersion.isNotBlank()) {
                                { ExpressiveCountBadge("v$appVersion") }
                            } else null,
                            onClick = { haptics.click(); onAbout() }
                        )
                    }
                }
            }
        }
    }
}
