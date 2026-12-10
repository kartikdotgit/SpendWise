package com.spendtrack.app.ui.auth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spendtrack.app.ui.SpendTrackBackButton
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveAuthTextField
import com.spendtrack.app.ui.components.ExpressiveOtpInputRow
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.components.ExpressiveWavyProgressBar
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun EmailOtpScreen(
    viewModel: AuthViewModel,
    onBack: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()
    val colors = MaterialTheme.colorScheme
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SpendTrackBackButton(
                onClick = {
                    haptics.click()
                    onBack()
                },
            )
            Surface(
                shape = CircleShape,
                color = colors.secondaryContainer,
            ) {
                Text(
                    text = "Step 2 of 2",
                    style = MaterialTheme.typography.labelLarge.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        ExpressiveWavyProgressBar(
            progress = 1.0f,
            color = colors.primary,
            trackColor = colors.surfaceContainerHighest,
        )

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ExpressiveTonalIconBadge(
                icon = if (uiState.isOtpVerified) Icons.Default.CheckCircle else Icons.Outlined.MarkEmailRead,
                contentDescription = null,
                containerColor = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
                polygon = MaterialShapes.Cookie12Sided,
                size = 72.dp,
                iconSize = 32.dp,
            )

            Text(
                text = if (uiState.isOtpVerified) "Email verified" else "Check your email",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
            )
            Text(
                text = if (uiState.isOtpVerified) {
                    "Cloud Sync is now enabled for your account."
                } else {
                    "Enter the 6-digit confirmation code sent to:"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )

            // Interactive Email Pill opening Change Email ModalBottomSheet
            Surface(
                onClick = {
                    if (!uiState.isVerifyingOtp && !uiState.isOtpVerified) {
                        haptics.click()
                        viewModel.openChangeEmailSheet()
                    }
                },
                shape = CircleShape,
                color = colors.secondaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = uiState.otpEmail.ifBlank { "No email" },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!uiState.isOtpVerified) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = "Change email",
                            tint = colors.onSecondaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        ExpressiveOtpInputRow(
            code = uiState.otpCode,
            onCodeChange = viewModel::onOtpCodeChange,
            isError = !uiState.otpError.isNullOrBlank() || uiState.otpConflict != null,
            enabled = !uiState.isVerifyingOtp && !uiState.isOtpVerified,
            onDone = viewModel::submitOtpVerification,
        )

        val bannerMessage = when {
            uiState.otpConflict != null ->
                "This device previously synced with another account (${uiState.otpConflict?.previousUserId?.take(8)}…). Sign in with the original account."
            else -> uiState.otpError
        }

        AnimatedVisibility(
            visible = !bannerMessage.isNullOrBlank(),
            enter = SpendTrackMotion.expandEnter(reducedMotion),
            exit = SpendTrackMotion.expandExit(reducedMotion),
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colors.errorContainer,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = colors.onErrorContainer,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = bannerMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (!uiState.resendMessage.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (uiState.resendIsError) colors.errorContainer else colors.primaryContainer.copy(alpha = 0.55f),
            ) {
                Text(
                    text = uiState.resendMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (uiState.resendIsError) colors.onErrorContainer else colors.onPrimaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }

        // Live 45s resend cooldown morphing into Resend code CTA
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedContent(
                targetState = uiState.resendCooldownSeconds > 0,
                transitionSpec = { SpendTrackMotion.numberTransition(reducedMotion) },
                label = "OtpResendTimerMorph",
            ) { waiting ->
                if (waiting) {
                    val formatted = String.format(Locale.US, "00:%02d", uiState.resendCooldownSeconds)
                    Text(
                        text = "Resend code in $formatted",
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                        color = colors.onSurfaceVariant,
                    )
                } else {
                    TextButton(
                        onClick = {
                            haptics.click()
                            viewModel.resendOtp()
                        },
                        enabled = !uiState.isResendingOtp && !uiState.isVerifyingOtp && !uiState.isOtpVerified,
                    ) {
                        Text(if (uiState.isResendingOtp) "Sending new code…" else "Resend code")
                    }
                }
            }
        }

        val verifyInteraction = remember { MutableInteractionSource() }
        Button(
            onClick = {
                haptics.click()
                viewModel.submitOtpVerification()
            },
            enabled = uiState.otpCode.length == 6 && !uiState.isVerifyingOtp && !uiState.isOtpVerified,
            shapes = ButtonDefaults.shapes(),
            interactionSource = verifyInteraction,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .pressScale(verifyInteraction, targetScale = SpendTrackMotion.ScaleButton),
        ) {
            if (uiState.isVerifyingOtp) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = colors.onPrimary,
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = when {
                    uiState.isOtpVerified -> "Verified"
                    uiState.isVerifyingOtp -> "Verifying…"
                    else -> "Verify & Enable Sync"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }

    if (uiState.showChangeEmailSheet) {
        val sheetBusy by rememberUpdatedState(uiState.isUpdatingEmail)
        val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            confirmValueChange = { target -> target != SheetValue.Hidden || !sheetBusy },
        )
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissChangeEmailSheet,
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
                            text = "Change email",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "We’ll send a new 6-digit confirmation code",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = viewModel::dismissChangeEmailSheet,
                        enabled = !uiState.isUpdatingEmail,
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                ExpressiveAuthTextField(
                    value = uiState.changeEmailInput,
                    onValueChange = viewModel::onChangeEmailInput,
                    label = "New email",
                    placeholder = "you@example.com",
                    leadingIcon = Icons.Outlined.Email,
                    errorText = uiState.changeEmailError,
                    enabled = !uiState.isUpdatingEmail,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { viewModel.submitChangeEmail() },
                    ),
                )

                Button(
                    onClick = {
                        haptics.click()
                        viewModel.submitChangeEmail()
                    },
                    enabled = !uiState.isUpdatingEmail,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    if (uiState.isUpdatingEmail) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (uiState.isUpdatingEmail) "Sending code…" else "Update email")
                }
            }
        }
    }
}
