package com.spendtrack.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics

/**
 * Borderless filled Material 3 Expressive input field (`surfaceContainer`, `18.dp` radius)
 * with a `1.5.dp` primary focus stroke, error tinting, leading icon, optional password
 * visibility toggle, and inline validation message.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpressiveAuthTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    placeholder: String? = null,
    errorText: String? = null,
    enabled: Boolean = true,
    isPassword: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = rememberSpendTrackHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    val isError = !errorText.isNullOrBlank()
    val shape = RoundedCornerShape(18.dp)

    val visualTransformation = if (isPassword && !passwordVisible) {
        PasswordVisualTransformation()
    } else {
        VisualTransformation.None
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = colors.onSurface,
        unfocusedTextColor = colors.onSurface,
        disabledTextColor = colors.onSurface.copy(alpha = 0.45f),
        errorTextColor = colors.onSurface,
        focusedContainerColor = colors.surfaceContainer,
        unfocusedContainerColor = colors.surfaceContainer,
        disabledContainerColor = colors.surfaceContainer.copy(alpha = 0.6f),
        errorContainerColor = colors.errorContainer.copy(alpha = 0.35f),
        cursorColor = colors.primary,
        errorCursorColor = colors.error,
        focusedBorderColor = colors.primary,
        unfocusedBorderColor = Color.Transparent,
        disabledBorderColor = Color.Transparent,
        errorBorderColor = colors.error,
        focusedLeadingIconColor = colors.primary,
        unfocusedLeadingIconColor = colors.onSurfaceVariant,
        errorLeadingIconColor = colors.error,
        focusedTrailingIconColor = colors.onSurfaceVariant,
        unfocusedTrailingIconColor = colors.onSurfaceVariant,
        errorTrailingIconColor = colors.error,
        focusedLabelColor = colors.primary,
        unfocusedLabelColor = colors.onSurfaceVariant,
        errorLabelColor = colors.error,
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(if (isError) colors.error else colors.primary),
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = interactionSource,
        ) { innerTextField ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = value,
                innerTextField = innerTextField,
                enabled = enabled,
                singleLine = true,
                visualTransformation = visualTransformation,
                interactionSource = interactionSource,
                isError = isError,
                label = { Text(label) },
                placeholder = placeholder?.let { hint ->
                    {
                        Text(
                            text = hint,
                            color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                        )
                    }
                },
                leadingIcon = leadingIcon?.let { icon ->
                    {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
                trailingIcon = when {
                    isPassword -> {
                        {
                            IconButton(
                                onClick = {
                                    haptics.selection()
                                    passwordVisible = !passwordVisible
                                },
                                enabled = enabled,
                            ) {
                                Icon(
                                    imageVector = if (passwordVisible) {
                                        Icons.Outlined.VisibilityOff
                                    } else {
                                        Icons.Outlined.Visibility
                                    },
                                    contentDescription = if (passwordVisible) "Hide password" else "Show password",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    trailingContent != null -> trailingContent
                    else -> null
                },
                colors = fieldColors,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                container = {
                    OutlinedTextFieldDefaults.Container(
                        enabled = enabled,
                        isError = isError,
                        interactionSource = interactionSource,
                        colors = fieldColors,
                        shape = shape,
                        focusedBorderThickness = 1.5.dp,
                        unfocusedBorderThickness = 0.dp,
                    )
                },
            )
        }

        if (isError) {
            Text(
                text = errorText.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}

/**
 * 6-digit Material 3 Expressive OTP input over a single hidden [BasicTextField]
 * supporting full 6-digit paste, backspace, IME Done, tabular numerals, active focus
 * highlight, and error feedback.
 */
@Composable
fun ExpressiveOtpInputRow(
    code: String,
    onCodeChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    enabled: Boolean = true,
    onDone: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val reducedMotion = rememberReducedMotionEnabled()
    val focusRequester = remember { FocusRequester() }
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val sanitized = code.filter(Char::isDigit).take(6)

    val textFieldValue = remember(sanitized) {
        TextFieldValue(
            text = sanitized,
            selection = TextRange(sanitized.length),
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                focusRequester.requestFocus()
            },
    ) {
        BasicTextField(
            value = textFieldValue,
            onValueChange = { updated ->
                val digits = updated.text.filter(Char::isDigit).take(6)
                onCodeChange(digits)
            },
            enabled = enabled,
            singleLine = true,
            interactionSource = interactionSource,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onDone = { onDone() },
            ),
            cursorBrush = SolidColor(Color.Transparent),
            modifier = Modifier
                .focusRequester(focusRequester)
                .size(1.dp)
                .alpha(0f)
                .semantics {
                    contentDescription = "6-digit confirmation code"
                },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (index in 0 until 6) {
                val digit = sanitized.getOrNull(index)?.toString().orEmpty()
                val isActiveSlot = isFocused && (
                    index == sanitized.length ||
                        (sanitized.length == 6 && index == 5)
                    )
                val targetContainer = when {
                    isError -> colors.errorContainer.copy(alpha = 0.4f)
                    isActiveSlot -> colors.primaryContainer.copy(alpha = 0.45f)
                    digit.isNotEmpty() -> colors.surfaceContainerHigh
                    else -> colors.surfaceContainer
                }
                val targetBorder = when {
                    isError -> colors.error
                    isActiveSlot -> colors.primary
                    digit.isNotEmpty() -> colors.outlineVariant.copy(alpha = 0.65f)
                    else -> Color.Transparent
                }
                val containerColor by animateColorAsState(
                    targetValue = targetContainer,
                    animationSpec = if (reducedMotion) snap() else tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
                    label = "OtpSlotContainer_$index",
                )
                val borderColor by animateColorAsState(
                    targetValue = targetBorder,
                    animationSpec = if (reducedMotion) snap() else tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
                    label = "OtpSlotBorder_$index",
                )

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = containerColor,
                    border = if (borderColor != Color.Transparent) {
                        BorderStroke(if (isActiveSlot || isError) 1.5.dp else 1.dp, borderColor)
                    } else null,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (digit.isNotEmpty()) {
                            Text(
                                text = digit,
                                style = MaterialTheme.typography.headlineSmall.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = if (isError) colors.error else colors.onSurface,
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            Text(
                                text = if (isActiveSlot) "|" else "•",
                                style = MaterialTheme.typography.titleLarge.tabular(),
                                color = if (isActiveSlot) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.4f),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}
