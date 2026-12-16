package com.spendtrack.app.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics

internal val ExpressiveDialogShape = RoundedCornerShape(28.dp)

/**
 * Unified Material 3 Expressive confirmation dialog with consistent button order,
 * 48dp touch targets, distinguishable destructive styling, and submission guards.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExpressiveConfirmationDialog(
    title: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    dismissLabel: String = "Cancel",
    message: String? = null,
    isDestructive: Boolean = false,
    icon: ImageVector? = if (isDestructive) Icons.Outlined.WarningAmber else null,
    confirmEnabled: Boolean = true,
    isSubmitting: Boolean = false,
    confirmModifier: Modifier = Modifier,
    dismissModifier: Modifier = Modifier,
    bodyContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val controlsEnabled = !isSubmitting

    AlertDialog(
        onDismissRequest = { if (controlsEnabled) onDismiss() },
        shape = ExpressiveDialogShape,
        containerColor = colors.surfaceContainerHigh,
        icon = icon?.let { vector ->
            {
                Icon(
                    imageVector = vector,
                    contentDescription = null,
                    tint = if (isDestructive) colors.error else colors.primary,
                )
            }
        },
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = if (bodyContent != null || !message.isNullOrBlank()) {
            {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!message.isNullOrBlank()) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    bodyContent?.invoke(this)
                }
            }
        } else null,
        confirmButton = {
            Button(
                onClick = {
                    if (controlsEnabled && confirmEnabled) {
                        if (isDestructive) haptics.reject() else haptics.confirm()
                        onConfirm()
                    }
                },
                enabled = controlsEnabled && confirmEnabled,
                shapes = ButtonDefaults.shapes(),
                colors = if (isDestructive) {
                    ButtonDefaults.buttonColors(
                        containerColor = colors.error,
                        contentColor = colors.onError,
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = confirmModifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (controlsEnabled) {
                        haptics.click()
                        onDismiss()
                    }
                },
                enabled = controlsEnabled,
                shapes = ButtonDefaults.shapes(),
                modifier = dismissModifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(dismissLabel)
            }
        },
    )
}
