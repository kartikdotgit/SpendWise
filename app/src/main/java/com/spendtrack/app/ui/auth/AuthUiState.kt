package com.spendtrack.app.ui.auth

import com.spendtrack.app.sync.remote.CloudAuthResult

sealed interface AuthNavigationEvent {
    data class OpenEmailOtp(val email: String) : AuthNavigationEvent
    data object ReturnToProfileAfterAuth : AuthNavigationEvent
    data class ReturnToSignUp(val prefilledEmail: String) : AuthNavigationEvent
}

data class AuthUiState(
    val isSupabaseConfigured: Boolean = true,
    // Log In
    val loginEmail: String = "",
    val loginPassword: String = "",
    val loginEmailError: String? = null,
    val loginPasswordError: String? = null,
    val loginBannerError: String? = null,
    val loginConflict: CloudAuthResult.CrossAccountBlocked? = null,
    val isSubmittingLogin: Boolean = false,
    // Password Reset sheet
    val showForgotPasswordSheet: Boolean = false,
    val resetEmail: String = "",
    val resetEmailError: String? = null,
    val isSendingReset: Boolean = false,
    val resetFeedback: String? = null,
    val resetSucceeded: Boolean = false,
    // Sign Up
    val signUpDisplayName: String = "",
    val signUpEmail: String = "",
    val signUpPassword: String = "",
    val signUpEmailError: String? = null,
    val signUpPasswordError: String? = null,
    val signUpBannerError: String? = null,
    val signUpConflict: CloudAuthResult.CrossAccountBlocked? = null,
    val passwordStrengthScore: Int = 0,
    val isSubmittingSignUp: Boolean = false,
    // Email Confirmation OTP
    val otpEmail: String = "",
    val otpCode: String = "",
    val otpError: String? = null,
    val isVerifyingOtp: Boolean = false,
    val isOtpVerified: Boolean = false,
    val resendCooldownSeconds: Int = 0,
    val isResendingOtp: Boolean = false,
    val resendMessage: String? = null,
    val resendIsError: Boolean = false,
    val otpConflict: CloudAuthResult.CrossAccountBlocked? = null,
    // Change Email on OTP screen
    val showChangeEmailSheet: Boolean = false,
    val changeEmailInput: String = "",
    val changeEmailError: String? = null,
    val isUpdatingEmail: Boolean = false,
) {
    val passwordStrengthLabel: String
        get() = when (passwordStrengthScore) {
            0 -> "Too short"
            1 -> "Weak"
            2 -> "Fair"
            3 -> "Good"
            else -> "Strong"
        }
}

internal object AuthValidation {
    private val emailRegex = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun isValidEmail(email: String): Boolean = emailRegex.matches(email.trim())

    fun computePasswordStrength(password: String): Int {
        if (password.length < 6) return 0
        var classes = 0
        if (password.any { it.isLowerCase() }) classes += 1
        if (password.any { it.isUpperCase() }) classes += 1
        if (password.any { it.isDigit() }) classes += 1
        if (password.any { !it.isLetterOrDigit() }) classes += 1

        return when {
            password.length >= 12 && classes >= 3 -> 4
            password.length >= 10 && classes >= 4 -> 4
            password.length >= 8 && classes >= 3 -> 3
            password.length >= 8 || classes >= 2 -> 2
            else -> 1
        }
    }
}
