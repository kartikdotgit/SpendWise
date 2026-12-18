package com.spendtrack.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics

private val TonalFieldShape = RoundedCornerShape(18.dp)

@Composable
internal fun rememberIsTrueBlackOled(): Boolean =
    MaterialTheme.colorScheme.background.luminance() < 0.01f

@Composable
internal fun spendTrackTonalBorder(
    focused: Boolean = false,
    accentBorderColor: Color? = null,
): BorderStroke? {
    val colors = MaterialTheme.colorScheme
    return when {
        accentBorderColor != null -> BorderStroke(1.dp, accentBorderColor)
        focused -> BorderStroke(1.5.dp, colors.primary)
        rememberIsTrueBlackOled() -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f))
        else -> null
    }
}

/**
 * Pill-track connected selector matching the approved M3 Expressive Add Transaction design.
 * Keeps every option at >=48.dp height for accessible touch targets while preserving pill shape.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun <T> SpendTrackTonalConnectedSelector(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.65f),
        shape = RoundedCornerShape(100),
        color = colors.surfaceContainer,
        border = spendTrackTonalBorder(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEach { item ->
                val isSelected = item == selected
                val interactionSource = remember { MutableInteractionSource() }
                val containerColor by animateColorAsState(
                    targetValue = if (isSelected) colors.primary else Color.Transparent,
                    animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastEffectsSpec(),
                    label = "ConnectedSelectorBg",
                )
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) colors.onPrimary else colors.onSurfaceVariant,
                    animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastEffectsSpec(),
                    label = "ConnectedSelectorFg",
                )
                Surface(
                    onClick = {
                        if (enabled && !isSelected) {
                            haptics.selection()
                            onSelect(item)
                        }
                    },
                    enabled = enabled,
                    interactionSource = interactionSource,
                    shape = RoundedCornerShape(100),
                    color = containerColor,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleButton),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label(item),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                            ),
                            color = contentColor,
                            textAlign = TextAlign.Center,
                            maxLines = if (fontScale > 1.3f) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                            autoSize = TextAutoSize.StepBased(
                                minFontSize = 9.sp,
                                maxFontSize = 13.sp,
                                stepSize = 0.5.sp,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Prominent Material 3 Expressive tonal hero card for primary rupee entry in transaction forms.
 */
@Composable
internal fun SpendTrackHeroAmountCard(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Amount (₹)",
    enabled: Boolean = true,
    lockedReason: String? = null,
    shape: Shape = MaterialTheme.shapes.largeIncreased,
    imeAction: ImeAction = ImeAction.Next,
) {
    var focused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val cardInteraction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val heroTextStyle = MaterialTheme.typography.headlineMedium.tabular().copy(
        fontWeight = FontWeight.Bold,
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.72f)
            .clip(shape)
            .clickable(
                enabled = enabled,
                interactionSource = cardInteraction,
                indication = null,
                onClick = { focusRequester.requestFocus() },
            ),
        shape = shape,
        color = if (focused && enabled) colors.surfaceContainerHigh else colors.surfaceContainer,
        border = spendTrackTonalBorder(focused = focused && enabled),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "₹",
                    style = heroTextStyle,
                    color = if (enabled) colors.primary else colors.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .width(IntrinsicSize.Min)
                        .defaultMinSize(minWidth = 72.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = "0.00",
                            style = heroTextStyle,
                            color = colors.onSurfaceVariant.copy(alpha = 0.50f),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        enabled = enabled,
                        singleLine = true,
                        textStyle = heroTextStyle.copy(
                            color = if (enabled) colors.primary else colors.onSurfaceVariant,
                            textAlign = TextAlign.Start,
                        ),
                        cursorBrush = SolidColor(colors.primary),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = imeAction,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .onFocusChanged { focused = it.isFocused }
                            .semantics { contentDescription = label },
                    )
                }
            }
            if (!lockedReason.isNullOrBlank()) {
                Text(
                    text = lockedReason,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * Borderless tonal TextField matching the approved M3 Expressive form field specification.
 */
@Composable
internal fun SpendTrackTonalTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supportingText: String? = null,
    prefixText: String? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    singleLine: Boolean = true,
    shape: Shape = TonalFieldShape,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val border = when {
        isError -> BorderStroke(1.5.dp, colors.error)
        focused && enabled -> BorderStroke(1.5.dp, colors.primary)
        rememberIsTrueBlackOled() -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f))
        else -> null
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (enabled) 1f else 0.72f),
            shape = shape,
            color = if (focused && enabled) colors.surfaceContainerHigh else colors.surfaceContainer,
            border = border,
        ) {
            TextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                isError = isError,
                singleLine = singleLine,
                label = {
                    Text(
                        text = label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                placeholder = placeholder?.let {
                    {
                        Text(
                            text = it,
                            color = colors.onSurfaceVariant.copy(alpha = 0.65f),
                        )
                    }
                },
                prefix = prefixText?.let {
                    {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyLarge.tabular(),
                            color = colors.onSurfaceVariant,
                        )
                    }
                },
                trailingIcon = trailingContent,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium).tabular(),
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    errorContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    errorIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused },
            )
        }
        if (!supportingText.isNullOrBlank()) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) colors.error else colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
    }
}

/**
 * Approved tonal selection trigger replacing legacy bordered DropdownMenu fields on refined forms.
 */
@Composable
internal fun SpendTrackTonalSelectionField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    badgeLabel: String = "Pick ›",
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
    shape: Shape = TonalFieldShape,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .alpha(if (enabled) 1f else 0.6f)
            .pressScale(interactionSource, targetScale = SpendTrackMotion.ScaleRow)
            .clip(shape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                onClick = {
                    haptics.click()
                    onClick()
                },
            ),
        shape = shape,
        color = colors.surfaceContainer,
        border = spendTrackTonalBorder(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!supportingText.isNullOrBlank()) {
                    Text(
                        text = supportingText,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(100),
                color = colors.surfaceContainerHighest,
                border = if (rememberIsTrueBlackOled()) BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.4f)) else null,
            ) {
                Text(
                    text = badgeLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
internal fun SpendTrackTonalDateField(
    label: String,
    dateText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = TonalFieldShape,
) {
    SpendTrackTonalSelectionField(
        label = label,
        value = dateText,
        onClick = onClick,
        badgeLabel = "Change",
        leadingIcon = Icons.Rounded.CalendarToday,
        modifier = modifier,
        shape = shape,
    )
}

/**
 * Consistent M3 Expressive toggle card replacing bare Checkboxes and ad-hoc Switch rows
 * on approved Add/Edit Transaction and Accounts forms.
 */
@Composable
internal fun SpendTrackTonalSwitchCard(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
    shape: Shape = TonalFieldShape,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.72f),
        shape = shape,
        color = colors.surfaceContainerLow,
        border = spendTrackTonalBorder(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .clip(shape)
                    .toggleable(
                        value = checked,
                        enabled = enabled,
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Switch,
                        onValueChange = { next ->
                            haptics.selection()
                            onCheckedChange(next)
                        },
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (enabled) colors.onSurface else colors.onSurfaceVariant,
                    )
                    if (!description.isNullOrBlank()) {
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                ExpressiveSwitch(
                    checked = checked,
                    onCheckedChange = null,
                    enabled = enabled,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                content = content,
            )
        }
    }
}

@Immutable
internal data class SearchableSheetOption(
    val label: String,
    val subtitle: String? = null,
)

/**
 * Searchable ModalBottomSheet picker matching the approved M3 Expressive Add Transaction design.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SearchableOptionBottomSheet(
    title: String,
    options: List<SearchableSheetOption>,
    selectedIndex: Int,
    searchPlaceholder: String = "Search options...",
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Expanded,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var query by rememberSaveable(title) { mutableStateOf("") }
    val indexedMatches = remember(options, query) {
        val trimmed = query.trim()
        options.mapIndexedNotNull { idx, item ->
            if (
                trimmed.isEmpty() ||
                item.label.contains(trimmed, ignoreCase = true) ||
                item.subtitle?.contains(trimmed, ignoreCase = true) == true
            ) {
                idx to item
            } else {
                null
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraExtraLarge,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        haptics.click()
                        onDismiss()
                    },
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            Surface(
                shape = TonalFieldShape,
                color = colors.surfaceContainer,
                border = spendTrackTonalBorder(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text(
                                text = searchPlaceholder,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                            cursorBrush = SolidColor(colors.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = searchPlaceholder },
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = { query = "" },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            if (indexedMatches.isEmpty()) {
                Surface(
                    shape = TonalFieldShape,
                    color = colors.surfaceContainer,
                    border = spendTrackTonalBorder(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No matching entries found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(indexedMatches, key = { _, pair -> pair.first }) { _, (origIndex, option) ->
                        val selected = origIndex == selectedIndex
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp)
                                .clip(TonalFieldShape)
                                .clickable(role = Role.Button) {
                                    haptics.selection()
                                    onSelect(origIndex)
                                    onDismiss()
                                },
                            shape = TonalFieldShape,
                            color = if (selected) colors.primaryContainer else colors.surfaceContainer,
                            border = if (rememberIsTrueBlackOled() && !selected) {
                                BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.35f))
                            } else null,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                        color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                                    )
                                    if (!option.subtitle.isNullOrBlank()) {
                                        Text(
                                            text = option.subtitle,
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            color = if (selected) {
                                                colors.onPrimaryContainer.copy(alpha = 0.85f)
                                            } else {
                                                colors.onSurfaceVariant
                                            },
                                        )
                                    }
                                }
                                if (selected) {
                                    Spacer(Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected",
                                        tint = colors.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp),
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

/**
 * Sticky bottom CTA bar shared by Add/Edit Transaction and Edit Account forms.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SpendTrackFormBottomBar(
    buttonText: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.background,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.4f))
            Button(
                onClick = onClick,
                enabled = enabled,
                shapes = ButtonDefaults.shapes(),
                interactionSource = interactionSource,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .heightIn(min = 52.dp)
                    .pressScale(interactionSource),
            ) {
                Text(
                    text = buttonText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 12.sp,
                        maxFontSize = 16.sp,
                        stepSize = 0.5.sp,
                    ),
                )
            }
        }
    }
}
