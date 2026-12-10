package com.spendtrack.app.ui.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.spendtrack.app.ui.SpendTrackBackButton
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveAuthTextField
import com.spendtrack.app.ui.components.ExpressiveWavyProgressBar
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.theme.SpendTrackThemeTokens

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SignUpScreen(
    viewModel: AuthViewModel,
    onBack: () -> Unit,
    onNavigateToLogin: () -> Unit,
) {
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()
    val colors = MaterialTheme.colorScheme
    val semanticColors = SpendTrackThemeTokens.semanticColors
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
        verticalArrangement = Arrangement.spacedBy(14.dp),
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
                    text = "Step 1 of 2",
                    style = MaterialTheme.typography.labelLarge.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        ExpressiveWavyProgressBar(
            progress = 0.5f,
            color = colors.primary,
            trackColor = colors.surfaceContainerHighest,
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Create account",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
            )
            Text(
                text = "Set up optional Cloud Sync while keeping your local ledger primary.",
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
                    text = "Supabase is not configured in local.properties. SpendWise works offline without an account.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ExpressiveAuthTextField(
                value = uiState.signUpDisplayName,
                onValueChange = viewModel::onSignUpDisplayNameChange,
                label = "Display name (optional)",
                placeholder = "e.g. Kartik",
                leadingIcon = Icons.Outlined.Person,
                enabled = !uiState.isSubmittingSignUp && uiState.isSupabaseConfigured,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Next,
                ),
            )

            ExpressiveAuthTextField(
                value = uiState.signUpEmail,
                onValueChange = viewModel::onSignUpEmailChange,
                label = "Email",
                placeholder = "you@example.com",
                leadingIcon = Icons.Outlined.Email,
                errorText = uiState.signUpEmailError,
                enabled = !uiState.isSubmittingSignUp && uiState.isSupabaseConfigured,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                ),
            )

            ExpressiveAuthTextField(
                value = uiState.signUpPassword,
                onValueChange = viewModel::onSignUpPasswordChange,
                label = "Password",
                leadingIcon = Icons.Outlined.Lock,
                errorText = uiState.signUpPasswordError,
                enabled = !uiState.isSubmittingSignUp && uiState.isSupabaseConfigured,
                isPassword = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { viewModel.submitSignUp() },
                ),
            )

            // Live 4-segment password strength meter
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val activeColor = when (uiState.passwordStrengthScore) {
                    0 -> colors.error
                    1 -> colors.error
                    2 -> semanticColors.warning
                    3 -> colors.primary
                    else -> semanticColors.positive
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (segment in 1..4) {
                        val filled = uiState.signUpPassword.isNotEmpty() && uiState.passwordStrengthScore >= segment
                        val segColor by animateColorAsState(
                            targetValue = if (filled) activeColor else colors.surfaceContainerHighest,
                            animationSpec = if (reducedMotion) snap() else tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
                            label = "PasswordStrengthSeg_$segment",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(5.dp)
                                .clip(CircleShape)
                                .background(segColor),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (uiState.signUpPassword.isEmpty()) "Minimum 6 characters" else "Strength: ${uiState.passwordStrengthLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (uiState.signUpPassword.isEmpty()) colors.onSurfaceVariant else activeColor,
                    )
                    Text(
                        text = "${uiState.signUpPassword.length} chars",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }

        // On-device privacy reassurance strip
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = colors.secondaryContainer.copy(alpha = 0.5f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = colors.onSecondaryContainer,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Raw PDFs, SMS messages, and notification text stay strictly on your device and are never uploaded.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSecondaryContainer,
                )
            }
        }

        val bannerMessage = when {
            uiState.signUpConflict != null ->
                "This device previously synced with another account (${uiState.signUpConflict?.previousUserId?.take(8)}…). Log in with the original account instead."
            else -> uiState.signUpBannerError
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

        val continueInteraction = remember { MutableInteractionSource() }
        Button(
            onClick = {
                haptics.click()
                viewModel.submitSignUp()
            },
            enabled = !uiState.isSubmittingSignUp && uiState.isSupabaseConfigured,
            shapes = ButtonDefaults.shapes(),
            interactionSource = continueInteraction,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .pressScale(continueInteraction, targetScale = SpendTrackMotion.ScaleButton),
        ) {
            if (uiState.isSubmittingSignUp) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = colors.onPrimary,
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = if (uiState.isSubmittingSignUp) "Creating account…" else "Continue",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Spacer(Modifier.weight(1f, fill = false))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "Already have an account?",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            TextButton(
                onClick = {
                    haptics.selection()
                    onNavigateToLogin()
                },
                enabled = !uiState.isSubmittingSignUp,
            ) {
                Text("Log in")
            }
        }
    }
}
