package com.spendtrack.app.ui.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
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
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.spendtrack.app.ui.SpendTrackBackButton
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveAuthTextField
import com.spendtrack.app.ui.components.ExpressiveTonalIconBadge
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    viewModel: AuthViewModel,
    onBack: () -> Unit,
    onNavigateToSignUp: () -> Unit,
    onContinueOffline: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()
    val colors = MaterialTheme.colorScheme
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.refreshConfigurationState()
    }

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
                    text = "Offline-first",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ExpressiveTonalIconBadge(
                icon = Icons.Outlined.CloudSync,
                contentDescription = null,
                containerColor = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
                polygon = MaterialShapes.Cookie9Sided,
                size = 64.dp,
                iconSize = 28.dp,
            )
            Text(
                text = "Welcome back",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
            )
            Text(
                text = "Log in to enable optional encrypted Cloud Sync across your devices.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }

        if (!uiState.isSupabaseConfigured) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colors.surfaceContainerLow,
            ) {
                Text(
                    text = "Supabase is not configured in local.properties. SpendWise remains fully functional offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ExpressiveAuthTextField(
                value = uiState.loginEmail,
                onValueChange = viewModel::onLoginEmailChange,
                label = "Email",
                placeholder = "you@example.com",
                leadingIcon = Icons.Outlined.Email,
                errorText = uiState.loginEmailError,
                enabled = !uiState.isSubmittingLogin && uiState.isSupabaseConfigured,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                ),
            )

            ExpressiveAuthTextField(
                value = uiState.loginPassword,
                onValueChange = viewModel::onLoginPasswordChange,
                label = "Password",
                leadingIcon = Icons.Outlined.Lock,
                errorText = uiState.loginPasswordError,
                enabled = !uiState.isSubmittingLogin && uiState.isSupabaseConfigured,
                isPassword = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { viewModel.submitLogin() },
                ),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = {
                        haptics.click()
                        viewModel.openForgotPasswordSheet()
                    },
                    enabled = !uiState.isSubmittingLogin && uiState.isSupabaseConfigured,
                ) {
                    Text("Forgot password?")
                }
            }
        }

        val bannerMessage = when {
            uiState.loginConflict != null ->
                "This device previously synced with another account (${uiState.loginConflict?.previousUserId?.take(8)}…). Sign in with the original account to prevent merging ledgers."
            else -> uiState.loginBannerError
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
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
                    if (bannerMessage?.contains("confirm", ignoreCase = true) == true) {
                        TextButton(
                            onClick = {
                                haptics.click()
                                viewModel.openUnconfirmedEmailOtpFromLogin()
                            },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text = "Enter 6-digit confirmation code",
                                color = colors.onErrorContainer,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        val submitInteraction = remember { MutableInteractionSource() }
        Button(
            onClick = {
                haptics.click()
                viewModel.submitLogin()
            },
            enabled = !uiState.isSubmittingLogin && uiState.isSupabaseConfigured,
            shapes = ButtonDefaults.shapes(),
            interactionSource = submitInteraction,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .pressScale(submitInteraction, targetScale = SpendTrackMotion.ScaleButton),
        ) {
            if (uiState.isSubmittingLogin) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = colors.onPrimary,
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = if (uiState.isSubmittingLogin) "Logging in…" else "Log In",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Spacer(Modifier.weight(1f, fill = false))

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "New to Cloud Sync?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                TextButton(
                    onClick = {
                        haptics.selection()
                        onNavigateToSignUp()
                    },
                    enabled = !uiState.isSubmittingLogin,
                ) {
                    Text("Create account")
                }
            }
            TextButton(
                onClick = {
                    haptics.click()
                    onContinueOffline()
                },
                enabled = !uiState.isSubmittingLogin,
            ) {
                Text(
                    text = "Continue offline",
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }

    if (uiState.showForgotPasswordSheet) {
        val sheetBusy by rememberUpdatedState(uiState.isSendingReset)
        val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            confirmValueChange = { target -> target != SheetValue.Hidden || !sheetBusy },
        )
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissForgotPasswordSheet,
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
                            text = "Reset password",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "We’ll send a password recovery link to your email",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = viewModel::dismissForgotPasswordSheet,
                        enabled = !uiState.isSendingReset,
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                ExpressiveAuthTextField(
                    value = uiState.resetEmail,
                    onValueChange = viewModel::onResetEmailChange,
                    label = "Account email",
                    placeholder = "you@example.com",
                    leadingIcon = Icons.Outlined.Email,
                    errorText = uiState.resetEmailError,
                    enabled = !uiState.isSendingReset,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { viewModel.submitPasswordReset() },
                    ),
                )

                if (!uiState.resetFeedback.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (uiState.resetSucceeded) colors.primaryContainer else colors.errorContainer,
                    ) {
                        Text(
                            text = uiState.resetFeedback.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (uiState.resetSucceeded) colors.onPrimaryContainer else colors.onErrorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                        )
                    }
                }

                Button(
                    onClick = {
                        haptics.click()
                        viewModel.submitPasswordReset()
                    },
                    enabled = !uiState.isSendingReset,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    if (uiState.isSendingReset) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (uiState.isSendingReset) "Sending…" else "Send reset link")
                }
            }
        }
    }
}
