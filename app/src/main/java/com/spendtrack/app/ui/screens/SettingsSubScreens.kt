package com.spendtrack.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context.CLIPBOARD_SERVICE
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spendtrack.app.data.local.BoundedFileReader
import com.spendtrack.app.data.repository.BackupInspectionResult
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.reminders.ReminderLeadTimes
import com.spendtrack.app.reminders.ReminderPreferences
import com.spendtrack.app.ui.FinanceViewModel
import com.spendtrack.app.ui.MAX_NAV_BAR_TABS
import com.spendtrack.app.ui.MIN_NAV_BAR_TABS
import com.spendtrack.app.ui.allNavBarDestinations
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveCountBadge
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveSettingsGroupCard
import com.spendtrack.app.ui.components.ExpressiveSettingsRow
import com.spendtrack.app.ui.components.ExpressiveSettingsSectionHeader
import com.spendtrack.app.ui.components.ExpressiveSettingsSwitchRow
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.components.SpendTrackTonalTextField
import com.spendtrack.app.ui.components.expressiveSegmentShape
import com.spendtrack.app.ui.components.spendTrackTonalBorder
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.defaultNavBarDestinationRoutes
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.moveNavBarDestination
import com.spendtrack.app.ui.resolveNavBarDestinations
import com.spendtrack.app.ui.sanitizeNavBarDestinationRoutes
import com.spendtrack.app.ui.theme.AppNavBarStyle
import com.spendtrack.app.ui.theme.AppThemeMode
import com.spendtrack.app.ui.theme.SpendTrackThemeTokens
import com.spendtrack.app.ui.toggleNavBarDestination
import com.spendtrack.app.ui.update.AppUpdateCheckController
import com.spendtrack.app.ui.update.AppUpdateCheckState
import com.spendtrack.app.ui.update.AppVersionCheckerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ReminderType { CARD, LOAN }

@Composable
internal fun AppearanceScreen(
    themeMode: AppThemeMode,
    trueBlack: Boolean,
    navBarStyle: AppNavBarStyle,
    navBarRoutes: List<String>,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onTrueBlackChange: (Boolean) -> Unit,
    onNavBarStyleChange: (AppNavBarStyle) -> Unit,
    onNavBarRoutesChange: (List<String>) -> Unit,
    onBack: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val sanitizedRoutes = remember(navBarRoutes) { sanitizeNavBarDestinationRoutes(navBarRoutes) }
    val activeDestinations = remember(sanitizedRoutes) { resolveNavBarDestinations(sanitizedRoutes) }
    val optionalDestinations = remember(sanitizedRoutes) {
        allNavBarDestinations.filter { it.route !in sanitizedRoutes }
    }
    val canAddMoreTabs = sanitizedRoutes.size < MAX_NAV_BAR_TABS
    val canRemoveTabs = sanitizedRoutes.size > MIN_NAV_BAR_TABS
    val isDefaultRoutes = sanitizedRoutes == defaultNavBarDestinationRoutes
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp + navBarsBottom),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Appearance",
                subtitle = "Theme & navigation bar",
                onBack = onBack,
                enforceMinTouchTargets = true,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }
        item { ExpressiveSettingsSectionHeader("Theme") }
        item {
            ExpressiveSettingsGroupCard {
                AppThemeMode.entries.forEachIndexed { index, mode ->
                    key(mode) {
                        val isSelected = themeMode == mode
                        val shape = expressiveSegmentShape(index, AppThemeMode.entries.size)
                        val rowInteraction = remember { MutableInteractionSource() }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                                .pressScale(rowInteraction, targetScale = SpendTrackMotion.ScaleRow)
                                .clip(shape)
                                .selectable(
                                    selected = isSelected,
                                    interactionSource = rowInteraction,
                                    indication = LocalIndication.current,
                                    role = Role.RadioButton,
                                    onClick = {
                                        haptics.selection()
                                        onThemeModeChange(mode)
                                    },
                                ),
                            shape = shape,
                            color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = spendTrackTonalBorder(focused = isSelected),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(mode.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                    Text(mode.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                RadioButton(
                                    selected = isSelected,
                                    onClick = null
                                )
                            }
                        }
                    }
                }
            }
        }
        item { ExpressiveSettingsSectionHeader("Additional options") }
        item {
            ExpressiveSettingsGroupCard {
                ExpressiveSettingsSwitchRow(
                    title = "True black",
                    sub = "Use pure black surfaces when dark theme is active.",
                    checked = trueBlack,
                    onCheckedChange = onTrueBlackChange,
                    icon = Icons.Outlined.Palette,
                    iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconTintColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = expressiveSegmentShape(0, 1),
                )
            }
        }
        item { ExpressiveSettingsSectionHeader("Navigation bar") }
        item {
            ExpressiveSettingsGroupCard {
                AppNavBarStyle.entries.forEachIndexed { index, style ->
                    key(style) {
                        val isSelected = navBarStyle == style
                        val shape = expressiveSegmentShape(index, AppNavBarStyle.entries.size)
                        val rowInteraction = remember { MutableInteractionSource() }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                                .pressScale(rowInteraction, targetScale = SpendTrackMotion.ScaleRow)
                                .clip(shape)
                                .selectable(
                                    selected = isSelected,
                                    interactionSource = rowInteraction,
                                    indication = LocalIndication.current,
                                    role = Role.RadioButton,
                                    onClick = {
                                        haptics.selection()
                                        onNavBarStyleChange(style)
                                    },
                                ),
                            shape = shape,
                            color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = spendTrackTonalBorder(focused = isSelected),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                NavBarStylePreviewBadge(style = style, isSelected = isSelected)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(style.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                    Text(style.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                RadioButton(
                                    selected = isSelected,
                                    onClick = null
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 16.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Customize nav bar icons",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    softWrap = true,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExpressiveCountBadge("${sanitizedRoutes.size} / $MAX_NAV_BAR_TABS items selected")
                    if (!isDefaultRoutes) {
                        TextButton(
                            onClick = {
                                haptics.selection()
                                onNavBarRoutesChange(defaultNavBarDestinationRoutes)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Reset", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = when {
                        !canAddMoreTabs -> "Applies to both Floating and Material nav bars. Maximum $MAX_NAV_BAR_TABS tabs selected — uncheck one to swap."
                        !canRemoveTabs -> "Applies to both Floating and Material nav bars. Minimum $MIN_NAV_BAR_TABS tabs required; Home stays first."
                        else -> "Applies to both Floating and Material nav bars. Reorder active tabs or add up to $MAX_NAV_BAR_TABS shortcuts."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                ExpressiveSettingsGroupCard {
                    val totalRows = activeDestinations.size + optionalDestinations.size
                    activeDestinations.forEachIndexed { index, dest ->
                        key(dest.route) {
                            val shape = expressiveSegmentShape(index, totalRows)
                            val isAnchored = dest.isAnchored
                            val canToggleOff = !isAnchored && canRemoveTabs
                            val canMoveUp = !isAnchored && index > 1
                            val canMoveDown = !isAnchored && index < activeDestinations.lastIndex
                            val rowInteraction = remember { MutableInteractionSource() }
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 56.dp)
                                    .then(
                                        if (canToggleOff) {
                                            Modifier.pressScale(rowInteraction, targetScale = SpendTrackMotion.ScaleRow)
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clip(shape)
                                    .then(
                                        if (isAnchored) {
                                            Modifier
                                        } else {
                                            Modifier.toggleable(
                                                value = true,
                                                enabled = canToggleOff,
                                                interactionSource = rowInteraction,
                                                indication = LocalIndication.current,
                                                role = Role.Checkbox,
                                                onValueChange = {
                                                    if (canToggleOff) {
                                                        haptics.selection()
                                                        onNavBarRoutesChange(toggleNavBarDestination(sanitizedRoutes, dest.route))
                                                    }
                                                },
                                            )
                                        }
                                    ),
                                shape = shape,
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                                border = spendTrackTonalBorder(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 14.dp, top = 10.dp, end = 4.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = dest.selectedIcon,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = dest.label,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (isAnchored) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                ) {
                                                    Text(
                                                        text = "Pinned #1",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = dest.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (isAnchored) {
                                        Icon(
                                            imageVector = Icons.Outlined.Lock,
                                            contentDescription = "Anchored first tab",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(end = 10.dp).size(18.dp),
                                        )
                                    } else {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(0.dp),
                                        ) {
                                            IconButton(
                                                onClick = {
                                                    haptics.selection()
                                                    onNavBarRoutesChange(moveNavBarDestination(sanitizedRoutes, dest.route, -1))
                                                },
                                                enabled = canMoveUp,
                                                modifier = Modifier.size(48.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.KeyboardArrowUp,
                                                    contentDescription = "Move ${dest.label} up",
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    haptics.selection()
                                                    onNavBarRoutesChange(moveNavBarDestination(sanitizedRoutes, dest.route, 1))
                                                },
                                                enabled = canMoveDown,
                                                modifier = Modifier.size(48.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                                    contentDescription = "Move ${dest.label} down",
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                            Checkbox(
                                                checked = true,
                                                enabled = canToggleOff,
                                                onCheckedChange = null,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    optionalDestinations.forEachIndexed { offset, dest ->
                        key(dest.route) {
                            val index = activeDestinations.size + offset
                            val shape = expressiveSegmentShape(index, totalRows)
                            val rowInteraction = remember { MutableInteractionSource() }
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 56.dp)
                                    .alpha(if (canAddMoreTabs) 1f else 0.52f)
                                    .then(
                                        if (canAddMoreTabs) {
                                            Modifier.pressScale(rowInteraction, targetScale = SpendTrackMotion.ScaleRow)
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clip(shape)
                                    .toggleable(
                                        value = false,
                                        enabled = canAddMoreTabs,
                                        interactionSource = rowInteraction,
                                        indication = LocalIndication.current,
                                        role = Role.Checkbox,
                                        onValueChange = {
                                            if (canAddMoreTabs) {
                                                haptics.selection()
                                                onNavBarRoutesChange(toggleNavBarDestination(sanitizedRoutes, dest.route))
                                            }
                                        },
                                    ),
                                shape = shape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = spendTrackTonalBorder(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 14.dp, top = 10.dp, end = 4.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = dest.icon,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = dest.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = dest.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Checkbox(
                                        checked = false,
                                        enabled = canAddMoreTabs,
                                        onCheckedChange = null,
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

@Composable
private fun NavBarStylePreviewBadge(
    style: AppNavBarStyle,
    isSelected: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val frameColor = if (isSelected) colors.primary.copy(alpha = 0.45f) else colors.outlineVariant.copy(alpha = 0.45f)
    val surfaceBg = colors.surfaceContainerHighest
    val accent = if (isSelected) colors.primary else colors.onSurfaceVariant
    val pillBg = colors.surfaceContainerLow
    Box(
        modifier = Modifier
            .size(width = 52.dp, height = 38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(surfaceBg)
            .border(1.dp, frameColor, RoundedCornerShape(10.dp))
            .padding(horizontal = 4.dp, vertical = 4.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        when (style) {
            AppNavBarStyle.FLOATING_PILL -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 1.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .height(11.dp)
                            .clip(CircleShape)
                            .background(pillBg)
                            .padding(horizontal = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(width = 7.dp, height = 5.dp).clip(CircleShape).background(accent))
                        Box(Modifier.size(4.dp).clip(CircleShape).background(colors.onSurfaceVariant.copy(alpha = 0.45f)))
                        Box(Modifier.size(4.dp).clip(CircleShape).background(colors.onSurfaceVariant.copy(alpha = 0.45f)))
                    }
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(RoundedCornerShape(3.5.dp))
                            .background(accent)
                    )
                }
            }
            AppNavBarStyle.MATERIAL -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 2.dp, end = 1.dp)
                            .size(8.dp)
                            .clip(RoundedCornerShape(2.5.dp))
                            .background(accent)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(12.dp)
                            .clip(RoundedCornerShape(bottomStart = 6.dp, bottomEnd = 6.dp))
                            .background(pillBg)
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(width = 9.dp, height = 4.dp).clip(CircleShape).background(accent))
                        Box(Modifier.size(width = 6.dp, height = 4.dp).clip(CircleShape).background(colors.onSurfaceVariant.copy(alpha = 0.45f)))
                        Box(Modifier.size(width = 6.dp, height = 4.dp).clip(CircleShape).background(colors.onSurfaceVariant.copy(alpha = 0.45f)))
                    }
                }
            }
        }
    }
}

@Composable
internal fun AboutScreen(
    onBack: () -> Unit,
    updateController: AppUpdateCheckController? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val clipboard = context.getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotionEnabled()
    val version = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
            .getOrDefault("")
    }
    val controller = remember(context, version, updateController) {
        updateController ?: AppUpdateCheckController.createDefault(context, version)
    }
    val updateState by controller.state.collectAsStateWithLifecycle()
    LaunchedEffect(controller) {
        if (controller.state.value is AppUpdateCheckState.Idle) {
            controller.checkForUpdates()
        }
    }
    fun copy(label: String, value: String) {
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }
    fun open(uri: String) { runCatching { uriHandler.openUri(uri) } }
    val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp + navBarsBottom),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            ExpressiveScreenHeader(
                title = "About",
                onBack = onBack,
                enforceMinTouchTargets = true,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                border = spendTrackTonalBorder(),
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
        item { ExpressiveSettingsSectionHeader("App updates") }
        item {
            val colors = MaterialTheme.colorScheme
            val semantic = SpendTrackThemeTokens.semanticColors
            val state = updateState
            val (statusBadge, statusBg, statusFg, icon) = when (state) {
                is AppUpdateCheckState.Idle,
                is AppUpdateCheckState.Checking -> listOf(
                    "Checking…",
                    colors.surfaceContainerHighest,
                    colors.onSurfaceVariant,
                    Icons.Outlined.Refresh,
                )
                is AppUpdateCheckState.UpToDate -> listOf(
                    "Up to date",
                    semantic.positive.copy(alpha = 0.14f),
                    semantic.positive,
                    Icons.Outlined.CheckCircle,
                )
                is AppUpdateCheckState.UpdateAvailable -> listOf(
                    "Update available",
                    colors.primaryContainer,
                    colors.onPrimaryContainer,
                    Icons.Outlined.NewReleases,
                )
                is AppUpdateCheckState.Offline -> listOf(
                    "Offline",
                    colors.surfaceContainerHighest,
                    colors.onSurfaceVariant,
                    Icons.Outlined.CloudOff,
                )
                is AppUpdateCheckState.UnableToCheck -> listOf(
                    "Unable to check",
                    colors.errorContainer,
                    colors.onErrorContainer,
                    Icons.Outlined.WarningAmber,
                )
            }
            @Suppress("UNCHECKED_CAST")
            val badgeText = statusBadge as String
            val badgeBgColor = statusBg as androidx.compose.ui.graphics.Color
            val badgeFgColor = statusFg as androidx.compose.ui.graphics.Color
            val statusIcon = icon as androidx.compose.ui.graphics.vector.ImageVector

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion)),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
                border = spendTrackTonalBorder(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(42.dp)
                                .background(badgeBgColor, RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (state is AppUpdateCheckState.Checking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.primary,
                                )
                            } else {
                                Icon(
                                    imageVector = statusIcon,
                                    contentDescription = null,
                                    tint = badgeFgColor,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Release Status",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface,
                                )
                                ExpressiveCountBadge(
                                    text = badgeText,
                                    containerColor = badgeBgColor,
                                    contentColor = badgeFgColor,
                                )
                            }
                            Text(
                                text = when (state) {
                                    is AppUpdateCheckState.Idle,
                                    is AppUpdateCheckState.Checking -> "Checking GitHub Releases…"
                                    is AppUpdateCheckState.UpToDate ->
                                        "Installed v${state.installedVersion} matches latest v${state.latestVersion}"
                                    is AppUpdateCheckState.UpdateAvailable ->
                                        "Installed v${state.installedVersion} · Available v${state.availableVersion}"
                                    is AppUpdateCheckState.Offline -> state.message
                                    is AppUpdateCheckState.UnableToCheck -> state.message
                                },
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ExpressiveCountBadge(
                            text = "Installed: v${state.installedVersion}",
                            containerColor = colors.surfaceContainerHigh,
                            contentColor = colors.onSurfaceVariant,
                        )
                        when (state) {
                            is AppUpdateCheckState.UpToDate -> ExpressiveCountBadge(
                                text = "Latest: v${state.latestVersion}",
                                containerColor = colors.surfaceContainerHigh,
                                contentColor = colors.onSurfaceVariant,
                            )
                            is AppUpdateCheckState.UpdateAvailable -> ExpressiveCountBadge(
                                text = "Available: v${state.availableVersion}",
                                containerColor = colors.primaryContainer,
                                contentColor = colors.onPrimaryContainer,
                            )
                            else -> Unit
                        }
                    }

                    val canCheck = state !is AppUpdateCheckState.Checking
                    val actionLabel = when (state) {
                        is AppUpdateCheckState.Checking -> "Checking…"
                        is AppUpdateCheckState.Offline,
                        is AppUpdateCheckState.UnableToCheck -> "Retry"
                        is AppUpdateCheckState.Idle,
                        is AppUpdateCheckState.UpToDate,
                        is AppUpdateCheckState.UpdateAvailable -> "Check again"
                    }
                    val openReleaseAction: @Composable (Modifier) -> Unit = { btnMod ->
                        if (state is AppUpdateCheckState.UpdateAvailable) {
                            @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                            Button(
                                onClick = {
                                    haptics.click()
                                    open(state.releaseUrl)
                                },
                                shapes = ButtonDefaults.shapes(),
                                modifier = btnMod.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text("Open Release")
                            }
                        }
                    }
                    val checkUpdateAction: @Composable (Modifier) -> Unit = { btnMod ->
                        @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                        FilledTonalButton(
                            onClick = {
                                haptics.click()
                                scope.launch { controller.checkForUpdates() }
                            },
                            enabled = canCheck,
                            shapes = ButtonDefaults.shapes(),
                            modifier = btnMod.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text(actionLabel)
                        }
                    }
                    val stackUpdateActions = state is AppUpdateCheckState.UpdateAvailable &&
                        LocalDensity.current.fontScale >= 1.35f
                    if (stackUpdateActions) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            openReleaseAction(Modifier.fillMaxWidth())
                            checkUpdateAction(Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            openReleaseAction(Modifier.weight(1f))
                            checkUpdateAction(
                                if (state is AppUpdateCheckState.UpdateAvailable) Modifier else Modifier.fillMaxWidth()
                            )
                        }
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
                    onClick = { haptics.click(); open(AppVersionCheckerConfig.TRUSTED_README_URL) }
                )
                ExpressiveSettingsRow(
                    title = "Latest release",
                    sub = "View the newest app release",
                    icon = Icons.Outlined.Info,
                    iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconTintColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = expressiveSegmentShape(1, 4),
                    onClick = { haptics.click(); open(AppVersionCheckerConfig.TRUSTED_RELEASES_PAGE_URL) }
                )
                ExpressiveSettingsRow(
                    title = "Report an issue",
                    sub = "Open a GitHub issue",
                    icon = Icons.Outlined.Info,
                    iconContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    iconTintColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    shape = expressiveSegmentShape(2, 4),
                    onClick = { haptics.click(); open(AppVersionCheckerConfig.TRUSTED_ISSUES_NEW_URL) }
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
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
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
    val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var editing by remember { mutableStateOf<ReminderType?>(null) }
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp + navBarsBottom),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Alerts & reminders",
                subtitle = "Lead times for upcoming bills & EMIs",
                onBack = onBack,
                enforceMinTouchTargets = true,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }
        item { ExpressiveSettingsSectionHeader("Notification preferences") }
        item {
            ExpressiveSettingsGroupCard {
                ExpressiveSettingsSwitchRow(
                    title = "Bill reminders",
                    sub = if (isEnabled) "Notifications enabled" else "Notifications disabled",
                    checked = isEnabled,
                    onCheckedChange = { next ->
                        isEnabled = next
                        ReminderPreferences.setNotificationsEnabled(context, next)
                    },
                    icon = Icons.Outlined.Notifications,
                    iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconTintColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = expressiveSegmentShape(0, 3),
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
                SpendTrackTonalTextField(
                    value = first,
                    onValueChange = { first = it.filter(Char::isDigit) },
                    label = "First reminder (days before)",
                    shape = RoundedCornerShape(20.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                SpendTrackTonalTextField(
                    value = second,
                    onValueChange = { second = it.filter(Char::isDigit) },
                    label = "Second reminder (days before)",
                    shape = RoundedCornerShape(20.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                if (!isValid) Text("Use two different positive day values.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val f = firstDays ?: return@Button
                    val s = secondDays ?: return@Button
                    onSave(ReminderLeadTimes(f, s))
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
    onCreateBackup: () -> Unit,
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
    val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val actionCount = 2 + (if (onImportStatement != null) 1 else 0) + (if (onOpenDataHealthAudit != null) 1 else 0)
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp + navBarsBottom),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Data & backup",
                onBack = onBack,
                enforceMinTouchTargets = true,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                border = spendTrackTonalBorder(),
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
                        Text("Nightly backups saved in private app storage", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        onCreateBackup()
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
            shape = com.spendtrack.app.ui.components.ExpressiveDialogShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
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
                            "SpendWise verified the valid JSON prefix up to byte ${inspection.validEndIndex}. Sanitize & recover clean data? This replaces all current local data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text("This permanently replaces all current local accounts, transactions, loans, and settings.")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptics.reject()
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
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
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
                    onClick = {
                        if (!isRestoring) {
                            haptics.click()
                            pendingRestore = null
                            pendingInspection = null
                        }
                    },
                    enabled = !isRestoring,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) { Text("Cancel") }
            }
        )
    }
}
