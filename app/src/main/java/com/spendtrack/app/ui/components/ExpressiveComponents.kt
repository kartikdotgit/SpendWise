package com.spendtrack.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalToggleButton
import androidx.compose.material3.FilledTonalToggleButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics

/** Applies tabular lining numerals so dynamic financial figures never jitter horizontally. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/**
 * Cohesive Material 3 Expressive screen header with tonal morphing back navigation,
 * bold title + optional supporting subtitle, and trailing actions.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    titleStyle: TextStyle = MaterialTheme.typography.headlineSmall,
    subtitleMaxLines: Int = 1,
    onBack: (() -> Unit)? = null,
    backContentDescription: String = "Back",
    enforceMinTouchTargets: Boolean = false,
    trailingContent: (@Composable RowScope.() -> Unit)? = null
) {
    val haptics = rememberSpendTrackHaptics()
    val backButtonSize = if (enforceMinTouchTargets) 48.dp else 44.dp
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (onBack != null) {
            val interactionSource = remember { MutableInteractionSource() }
            FilledTonalIconButton(
                onClick = {
                    haptics.click()
                    onBack()
                },
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                interactionSource = interactionSource,
                modifier = Modifier
                    .size(backButtonSize)
                    .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleIcon)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = backContentDescription,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = titleStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = subtitleMaxLines,
                    overflow = if (subtitleMaxLines == 1) TextOverflow.Ellipsis else TextOverflow.Clip
                )
            }
        }
        if (trailingContent != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                content = trailingContent
            )
        }
    }
}

/**
 * Material 3 Expressive connected toggle button group with tactile spring scale
 * and shape morphing across leading, middle, and trailing segments.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> ExpressiveConnectedButtonGroup(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    icon: ((T) -> ImageVector?)? = null,
    fillWidth: Boolean = true,
    height: Dp = 42.dp,
    textStyle: TextStyle = MaterialTheme.typography.labelLarge,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
    enabled: Boolean = true,
) {
    val haptics = rememberSpendTrackHaptics()
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEachIndexed { index, item ->
            val checked = item == selected
            val interactionSource = remember { MutableInteractionSource() }
            val shapes = when {
                options.size <= 1 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                index == options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            val itemIcon = icon?.invoke(item)
            FilledTonalToggleButton(
                checked = checked,
                onCheckedChange = {
                    if (enabled && !checked) {
                        haptics.selection()
                        onSelect(item)
                    }
                },
                enabled = enabled,
                shapes = shapes,
                colors = FilledTonalToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    checkedContainerColor = MaterialTheme.colorScheme.primary,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimary
                ),
                contentPadding = contentPadding,
                interactionSource = interactionSource,
                modifier = (if (fillWidth) Modifier.weight(1f) else Modifier)
                    .height(height)
                    .pressScale(interactionSource)
            ) {
                if (itemIcon != null) {
                    Icon(
                        imageVector = itemIcon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = label(item),
                    style = textStyle,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Expressive tonal selection card replacing flat outlined dropdown buttons in forms and dialogs. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveSelectionField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    leadingIcon: ImageVector? = null,
    leadingTint: Color = MaterialTheme.colorScheme.primary,
    trailingIcon: ImageVector = Icons.Rounded.KeyboardArrowDown,
    expanded: Boolean = false
) {
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "SelectionArrowRotation"
    )
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleRow)
            .clip(MaterialTheme.shapes.large)
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current) {
                haptics.click()
                onClick()
            },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (expanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (leadingIcon != null) {
                ExpressiveTonalIconBadge(
                    icon = leadingIcon,
                    contentDescription = null,
                    containerColor = leadingTint.copy(alpha = 0.14f),
                    contentColor = leadingTint,
                    polygon = MaterialShapes.Cookie9Sided,
                    size = 38.dp,
                    iconSize = 18.dp
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!supportingText.isNullOrBlank()) {
                    Text(
                        text = supportingText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = trailingIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer {
                        if (trailingIcon == Icons.Rounded.KeyboardArrowDown) {
                            rotationZ = arrowRotation
                        }
                    }
            )
        }
    }
}

/** Expressive tonal date selector surface with tabular date typography. */
@Composable
fun ExpressiveDateButton(
    label: String,
    dateText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ExpressiveSelectionField(
        label = label,
        value = dateText,
        onClick = onClick,
        modifier = modifier,
        leadingIcon = Icons.Rounded.CalendarToday,
        leadingTint = MaterialTheme.colorScheme.primary
    )
}

/** Expressive polygon-backed icon emblem using MaterialShapes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveTonalIconBadge(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    polygon: RoundedPolygon = MaterialShapes.Cookie9Sided,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp
) {
    val badgeShape = if (polygon === MaterialShapes.Circle) CircleShape else polygon.toShape()
    Surface(
        modifier = modifier.size(size),
        shape = badgeShape,
        color = containerColor
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = contentColor,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Material 3 Expressive wavy determinate progress bar animated with the expressive
 * effects motion spec.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveWavyProgressBar(
    progress: Float,
    color: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    animateWave: Boolean = false,
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val clamped = progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "WavyProgress"
    )
    LinearWavyProgressIndicator(
        progress = { animatedProgress },
        modifier = modifier.fillMaxWidth(),
        color = color,
        trackColor = trackColor,
        amplitude = { p -> if (p <= 0.01f || p >= 0.995f) 0f else 0.7f },
        waveSpeed = if (reducedMotion || !animateWave) 0.dp else 12.dp,
        gapSize = WavyProgressIndicatorDefaults.LinearIndicatorTrackGapSize
    )
}

/** Consistent expressive section header with optional pill badge and trailing action. */
@Composable
fun ExpressiveSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!badgeText.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(100),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold).tabular(),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
        if (trailingContent != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                content = trailingContent
            )
        }
    }
}

/** Reusable Material 3 Expressive empty-state hero card with shaped icon badge and optional CTA. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveEmptyStateCard(
    title: String,
    message: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val haptics = rememberSpendTrackHaptics()
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ExpressiveTonalIconBadge(
                icon = icon,
                contentDescription = null,
                containerColor = accentColor.copy(alpha = 0.14f),
                contentColor = accentColor,
                polygon = MaterialShapes.Cookie9Sided,
                size = 64.dp,
                iconSize = 28.dp
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                Spacer(Modifier.height(4.dp))
                val interactionSource = remember { MutableInteractionSource() }
                Button(
                    onClick = {
                        haptics.click()
                        onAction()
                    },
                    shapes = ButtonDefaults.shapes(),
                    interactionSource = interactionSource,
                    modifier = Modifier.pressScale(interactionSource)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

/** Material 3 Expressive switch with animated Check/Close thumb badge and haptic tick. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()
    val thumbScale by animateFloatAsState(
        targetValue = if (checked) 1f else 0.92f,
        animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "ExpressiveSwitchThumbScale",
    )
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange?.let { callback ->
            { next ->
                haptics.selection()
                callback(next)
            }
        },
        enabled = enabled,
        modifier = modifier,
        thumbContent = {
            Icon(
                imageVector = if (checked) Icons.Default.Check else Icons.Default.Close,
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

/** Asymmetric 20.dp / 4.dp paired Material 3 Expressive split-button action bar. */
@Composable
fun ExpressiveSplitActionBar(
    leadingLabel: String,
    trailingLabel: String,
    onLeadingClick: () -> Unit,
    onTrailingClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    trailingContentDescription: String? = null,
    enabled: Boolean = true,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val leadingShape = RoundedCornerShape(
        topStart = 20.dp,
        bottomStart = 20.dp,
        topEnd = 4.dp,
        bottomEnd = 4.dp,
    )
    val trailingShape = RoundedCornerShape(
        topStart = 4.dp,
        bottomStart = 4.dp,
        topEnd = 20.dp,
        bottomEnd = 20.dp,
    )
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val leadingInteraction = remember { MutableInteractionSource() }
        Surface(
            onClick = {
                haptics.click()
                onLeadingClick()
            },
            enabled = enabled,
            interactionSource = leadingInteraction,
            shape = leadingShape,
            color = colors.primaryContainer,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 44.dp)
                .pressScale(leadingInteraction, targetScale = SpendTrackMotion.ScaleButton),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = colors.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = leadingLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onPrimaryContainer,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val trailingInteraction = remember { MutableInteractionSource() }
        Surface(
            onClick = {
                haptics.click()
                onTrailingClick()
            },
            enabled = enabled,
            interactionSource = trailingInteraction,
            shape = trailingShape,
            color = colors.secondaryContainer,
            modifier = Modifier
                .heightIn(min = 44.dp)
                .pressScale(trailingInteraction, targetScale = SpendTrackMotion.ScaleButton),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = trailingLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (trailingIcon != null) {
                    Icon(
                        imageVector = trailingIcon,
                        contentDescription = trailingContentDescription,
                        tint = colors.onSecondaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
