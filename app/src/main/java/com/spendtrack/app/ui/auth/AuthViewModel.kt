package com.spendtrack.app.ui.auth

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.spendtrack.app.sync.remote.CloudActionResult
import com.spendtrack.app.sync.remote.CloudAuthManager
import com.spendtrack.app.sync.remote.CloudAuthManagerProvider
import com.spendtrack.app.sync.remote.CloudAuthResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AuthViewModel internal constructor(
    private val authManager: CloudAuthManager,
    private val cooldownSeconds: Int = DEFAULT_COOLDOWN_SECONDS,
    private val cooldownTickMs: Long = DEFAULT_TICK_MS,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
    private val nowMs: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AuthUiState(
            isSupabaseConfigured = authManager.isConfigured(),
            otpEmail = savedStateHandle[OTP_EMAIL] ?: "",
            resendCooldownSeconds = remainingCooldownSeconds(),
        ),
    )
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<AuthNavigationEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<AuthNavigationEvent> = _events.asSharedFlow()

    private var inMemorySignUpPassword: String? = null
    private var cooldownJob: Job? = null
    private var activeAuthJob: Job? = null

    init {
        if (_uiState.value.resendCooldownSeconds > 0) resumeResendCooldown()
    }

    fun refreshConfigurationState() {
        _uiState.update { it.copy(isSupabaseConfigured = authManager.isConfigured()) }
    }

    // --- Log In ---

    fun onLoginEmailChange(value: String) {
        _uiState.update {
            it.copy(
                loginEmail = value,
                loginEmailError = null,
                loginBannerError = null,
                loginConflict = null,
            )
        }
    }

    fun onLoginPasswordChange(value: String) {
        _uiState.update {
            it.copy(
                loginPassword = value,
                loginPasswordError = null,
                loginBannerError = null,
                loginConflict = null,
            )
        }
    }

    fun submitLogin() {
        val snapshot = _uiState.value
        if (activeAuthJob?.isActive == true || snapshot.isSubmittingLogin) return
        if (!authManager.isConfigured()) {
            _uiState.update {
                it.copy(
                    isSupabaseConfigured = false,
                    loginBannerError = "Supabase is not configured in local.properties.",
                )
            }
            return
        }
        val cleanEmail = snapshot.loginEmail.trim()
        val emailError = if (!AuthValidation.isValidEmail(cleanEmail)) "Enter a valid email address." else null
        val passwordError = if (snapshot.loginPassword.length < 6) "Password must be at least 6 characters." else null
        if (emailError != null || passwordError != null) {
            _uiState.update {
                it.copy(
                    loginEmailError = emailError,
                    loginPasswordError = passwordError,
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                isSubmittingLogin = true,
                loginEmailError = null,
                loginPasswordError = null,
                loginBannerError = null,
                loginConflict = null,
            )
        }
        activeAuthJob = viewModelScope.launch {
            val result = authManager.signIn(cleanEmail, snapshot.loginPassword)
            ensureActive()
            when (result) {
                is CloudAuthResult.Authenticated -> {
                    clearSensitiveInputs()
                    _uiState.update { it.copy(isSubmittingLogin = false) }
                    _events.tryEmit(AuthNavigationEvent.ReturnToProfileAfterAuth)
                }
                is CloudAuthResult.EmailConfirmationRequired -> {
                    _uiState.update { it.copy(isSubmittingLogin = false, loginPassword = "") }
                    prepareOtpScreen(result.email, startCooldown = false)
                    _events.tryEmit(AuthNavigationEvent.OpenEmailOtp(result.email))
                }
                is CloudAuthResult.CrossAccountBlocked -> {
                    clearSensitiveInputs()
                    _uiState.update {
                        it.copy(
                            isSubmittingLogin = false,
                            loginConflict = result,
                        )
                    }
                }
                is CloudAuthResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isSubmittingLogin = false,
                            loginBannerError = result.message,
                        )
                    }
                }
            }
        }
    }

    fun openUnconfirmedEmailOtpFromLogin() {
        val cleanEmail = _uiState.value.loginEmail.trim()
        if (!AuthValidation.isValidEmail(cleanEmail)) {
            _uiState.update { it.copy(loginEmailError = "Enter your email address first.") }
            return
        }
        _uiState.update { it.copy(loginPassword = "", loginBannerError = null) }
        prepareOtpScreen(cleanEmail, startCooldown = false)
        _events.tryEmit(AuthNavigationEvent.OpenEmailOtp(cleanEmail))
    }

    // --- Password Reset ---

    fun openForgotPasswordSheet() {
        val prefill = _uiState.value.loginEmail.trim()
        _uiState.update {
            it.copy(
                showForgotPasswordSheet = true,
                resetEmail = prefill,
                resetEmailError = null,
                resetFeedback = null,
                resetSucceeded = false,
            )
        }
    }

    fun dismissForgotPasswordSheet() {
        if (_uiState.value.isSendingReset) return
        _uiState.update {
            it.copy(
                showForgotPasswordSheet = false,
                resetEmailError = null,
                resetFeedback = null,
                resetSucceeded = false,
            )
        }
    }

    fun onResetEmailChange(value: String) {
        _uiState.update {
            it.copy(
                resetEmail = value,
                resetEmailError = null,
                resetFeedback = null,
            )
        }
    }

    fun submitPasswordReset() {
        val snapshot = _uiState.value
        if (activeAuthJob?.isActive == true || snapshot.isSendingReset) return
        if (!authManager.isConfigured()) {
            _uiState.update {
                it.copy(
                    isSupabaseConfigured = false,
                    resetFeedback = "Supabase is not configured in local.properties.",
                    resetSucceeded = false,
                )
            }
            return
        }
        val cleanEmail = snapshot.resetEmail.trim()
        if (!AuthValidation.isValidEmail(cleanEmail)) {
            _uiState.update { it.copy(resetEmailError = "Enter a valid email address.") }
            return
        }
        _uiState.update {
            it.copy(
                isSendingReset = true,
                resetEmailError = null,
                resetFeedback = null,
                resetSucceeded = false,
            )
        }
        activeAuthJob = viewModelScope.launch {
            val result = authManager.resetPasswordForEmail(cleanEmail)
            ensureActive()
            when (result) {
                is CloudActionResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isSendingReset = false,
                            resetFeedback = result.note ?: "Password reset email sent.",
                            resetSucceeded = true,
                        )
                    }
                }
                is CloudActionResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isSendingReset = false,
                            resetFeedback = result.message,
                            resetSucceeded = false,
                        )
                    }
                }
            }
        }
    }

    // --- Sign Up ---

    fun onSignUpDisplayNameChange(value: String) {
        _uiState.update {
            it.copy(
                signUpDisplayName = value.take(60),
                signUpBannerError = null,
            )
        }
    }

    fun onSignUpEmailChange(value: String) {
        _uiState.update {
            it.copy(
                signUpEmail = value,
                signUpEmailError = null,
                signUpBannerError = null,
                signUpConflict = null,
            )
        }
    }

    fun onSignUpPasswordChange(value: String) {
        _uiState.update {
            it.copy(
                signUpPassword = value,
                signUpPasswordError = null,
                signUpBannerError = null,
                signUpConflict = null,
                passwordStrengthScore = AuthValidation.computePasswordStrength(value),
            )
        }
    }

    fun prefillSignUpEmail(email: String) {
        _uiState.update {
            it.copy(
                signUpEmail = email,
                signUpEmailError = null,
                signUpBannerError = null,
            )
        }
    }

    fun submitSignUp() {
        val snapshot = _uiState.value
        if (activeAuthJob?.isActive == true || snapshot.isSubmittingSignUp) return
        if (!authManager.isConfigured()) {
            _uiState.update {
                it.copy(
                    isSupabaseConfigured = false,
                    signUpBannerError = "Supabase is not configured in local.properties.",
                )
            }
            return
        }
        val cleanEmail = snapshot.signUpEmail.trim()
        val emailError = if (!AuthValidation.isValidEmail(cleanEmail)) "Enter a valid email address." else null
        val passwordError = if (snapshot.signUpPassword.length < 6) "Password must be at least 6 characters." else null
        if (emailError != null || passwordError != null) {
            _uiState.update {
                it.copy(
                    signUpEmailError = emailError,
                    signUpPasswordError = passwordError,
                )
            }
            return
        }

        val passwordAttempt = snapshot.signUpPassword
        val displayNameAttempt = snapshot.signUpDisplayName.trim().takeIf { it.isNotEmpty() }

        _uiState.update {
            it.copy(
                isSubmittingSignUp = true,
                signUpEmailError = null,
                signUpPasswordError = null,
                signUpBannerError = null,
                signUpConflict = null,
            )
        }
        activeAuthJob = viewModelScope.launch {
            val result = authManager.signUp(cleanEmail, passwordAttempt, displayNameAttempt)
            ensureActive()
            when (result) {
                is CloudAuthResult.Authenticated -> {
                    clearSensitiveInputs()
                    _uiState.update { it.copy(isSubmittingSignUp = false) }
                    _events.tryEmit(AuthNavigationEvent.ReturnToProfileAfterAuth)
                }
                is CloudAuthResult.EmailConfirmationRequired -> {
                    inMemorySignUpPassword = passwordAttempt
                    _uiState.update {
                        it.copy(
                            isSubmittingSignUp = false,
                            signUpPassword = "",
                            passwordStrengthScore = 0,
                        )
                    }
                    prepareOtpScreen(result.email, startCooldown = true)
                    _events.tryEmit(AuthNavigationEvent.OpenEmailOtp(result.email))
                }
                is CloudAuthResult.CrossAccountBlocked -> {
                    clearSensitiveInputs()
                    _uiState.update {
                        it.copy(
                            isSubmittingSignUp = false,
                            signUpConflict = result,
                        )
                    }
                }
                is CloudAuthResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isSubmittingSignUp = false,
                            signUpBannerError = result.message,
                        )
                    }
                }
            }
        }
    }

    // --- Email Confirmation OTP ---

    fun prepareOtpScreen(email: String, startCooldown: Boolean = true) {
        savedStateHandle[OTP_EMAIL] = email.trim()
        _uiState.update {
            it.copy(
                otpEmail = email.trim(),
                otpCode = "",
                otpError = null,
                isVerifyingOtp = false,
                isOtpVerified = false,
                isResendingOtp = false,
                resendMessage = null,
                resendIsError = false,
                otpConflict = null,
                showChangeEmailSheet = false,
                changeEmailInput = email.trim(),
                changeEmailError = null,
                isUpdatingEmail = false,
            )
        }
        if (startCooldown) {
            startResendCooldown()
        } else {
            clearResendCooldown()
        }
    }

    fun onOtpCodeChange(rawCode: String) {
        val digits = rawCode.filter(Char::isDigit).take(6)
        _uiState.update {
            it.copy(
                otpCode = digits,
                otpError = null,
                otpConflict = null,
            )
        }
    }

    fun submitOtpVerification() {
        val snapshot = _uiState.value
        if (activeAuthJob?.isActive == true || snapshot.isVerifyingOtp || snapshot.isOtpVerified) return
        if (!authManager.isConfigured()) {
            _uiState.update {
                it.copy(
                    isSupabaseConfigured = false,
                    otpError = "Supabase is not configured in local.properties.",
                )
            }
            return
        }
        val cleanCode = snapshot.otpCode.filter(Char::isDigit).take(6)
        if (cleanCode.length != 6) {
            _uiState.update { it.copy(otpError = "Enter all 6 digits from your confirmation email.") }
            return
        }
        _uiState.update {
            it.copy(
                isVerifyingOtp = true,
                otpError = null,
                otpConflict = null,
            )
        }
        activeAuthJob = viewModelScope.launch {
            val result = authManager.verifyEmailOtp(snapshot.otpEmail, cleanCode)
            ensureActive()
            when (result) {
                is CloudAuthResult.Authenticated -> {
                    clearSensitiveInputs()
                    clearResendCooldown()
                    _uiState.update {
                        it.copy(
                            isVerifyingOtp = false,
                            isOtpVerified = true,
                            resendCooldownSeconds = 0,
                        )
                    }
                    _events.tryEmit(AuthNavigationEvent.ReturnToProfileAfterAuth)
                }
                is CloudAuthResult.CrossAccountBlocked -> {
                    clearSensitiveInputs()
                    _uiState.update {
                        it.copy(
                            isVerifyingOtp = false,
                            otpConflict = result,
                        )
                    }
                }
                is CloudAuthResult.EmailConfirmationRequired -> {
                    _uiState.update {
                        it.copy(
                            isVerifyingOtp = false,
                            otpError = "Confirmation is still pending. Check the latest email code.",
                        )
                    }
                }
                is CloudAuthResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isVerifyingOtp = false,
                            otpError = result.message,
                        )
                    }
                }
            }
        }
    }

    fun resendOtp() {
        val snapshot = _uiState.value
        if (activeAuthJob?.isActive == true || snapshot.isResendingOtp || snapshot.resendCooldownSeconds > 0) return
        if (!authManager.isConfigured()) {
            _uiState.update {
                it.copy(
                    isSupabaseConfigured = false,
                    resendMessage = "Supabase is not configured in local.properties.",
                    resendIsError = true,
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                isResendingOtp = true,
                resendMessage = null,
                resendIsError = false,
                otpError = null,
            )
        }
        activeAuthJob = viewModelScope.launch {
            val result = authManager.resendSignupOtp(snapshot.otpEmail)
            ensureActive()
            when (result) {
                is CloudActionResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isResendingOtp = false,
                            resendMessage = result.note ?: "A fresh 6-digit code was sent.",
                            resendIsError = false,
                        )
                    }
                    startResendCooldown()
                }
                is CloudActionResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isResendingOtp = false,
                            resendMessage = result.message,
                            resendIsError = true,
                        )
                    }
                }
            }
        }
    }

    // --- Change Email on OTP screen ---

    fun openChangeEmailSheet() {
        _uiState.update {
            it.copy(
                showChangeEmailSheet = true,
                changeEmailInput = it.otpEmail,
                changeEmailError = null,
            )
        }
    }

    fun dismissChangeEmailSheet() {
        if (_uiState.value.isUpdatingEmail) return
        _uiState.update {
            it.copy(
                showChangeEmailSheet = false,
                changeEmailError = null,
            )
        }
    }

    fun onChangeEmailInput(value: String) {
        _uiState.update {
            it.copy(
                changeEmailInput = value,
                changeEmailError = null,
            )
        }
    }

    fun submitChangeEmail() {
        val snapshot = _uiState.value
        if (activeAuthJob?.isActive == true || snapshot.isUpdatingEmail) return
        val newEmail = snapshot.changeEmailInput.trim()
        if (!AuthValidation.isValidEmail(newEmail)) {
            _uiState.update { it.copy(changeEmailError = "Enter a valid email address.") }
            return
        }
        if (newEmail.equals(snapshot.otpEmail.trim(), ignoreCase = true)) {
            _uiState.update { it.copy(changeEmailError = "Enter a different email address.") }
            return
        }

        val cachedPassword = inMemorySignUpPassword
        if (cachedPassword == null) {
            _uiState.update {
                it.copy(
                    showChangeEmailSheet = false,
                    signUpEmail = newEmail,
                    signUpEmailError = null,
                    signUpBannerError = null,
                )
            }
            _events.tryEmit(AuthNavigationEvent.ReturnToSignUp(newEmail))
            return
        }

        _uiState.update { it.copy(isUpdatingEmail = true, changeEmailError = null) }
        val displayName = snapshot.signUpDisplayName.trim().takeIf { it.isNotEmpty() }
        activeAuthJob = viewModelScope.launch {
            val result = authManager.signUp(newEmail, cachedPassword, displayName)
            ensureActive()
            when (result) {
                is CloudAuthResult.Authenticated -> {
                    clearSensitiveInputs()
                    _uiState.update {
                        it.copy(
                            isUpdatingEmail = false,
                            showChangeEmailSheet = false,
                        )
                    }
                    _events.tryEmit(AuthNavigationEvent.ReturnToProfileAfterAuth)
                }
                is CloudAuthResult.EmailConfirmationRequired -> {
                    savedStateHandle[OTP_EMAIL] = result.email
                    _uiState.update {
                        it.copy(
                            isUpdatingEmail = false,
                            showChangeEmailSheet = false,
                            signUpEmail = result.email,
                            otpEmail = result.email,
                            otpCode = "",
                            otpError = null,
                            resendMessage = "Confirmation code sent to ${result.email}.",
                            resendIsError = false,
                        )
                    }
                    startResendCooldown()
                }
                is CloudAuthResult.CrossAccountBlocked -> {
                    clearSensitiveInputs()
                    _uiState.update {
                        it.copy(
                            isUpdatingEmail = false,
                            showChangeEmailSheet = false,
                            otpConflict = result,
                        )
                    }
                }
                is CloudAuthResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isUpdatingEmail = false,
                            changeEmailError = result.message,
                        )
                    }
                }
            }
        }
    }

    private fun startResendCooldown() {
        savedStateHandle[RESEND_COOLDOWN_END_MS] = nowMs() + cooldownSeconds * cooldownTickMs
        resumeResendCooldown()
    }

    private fun remainingCooldownSeconds(): Int {
        val end = savedStateHandle.get<Long>(RESEND_COOLDOWN_END_MS) ?: return 0
        val remainingMs = (end - nowMs()).coerceIn(0L, cooldownSeconds * cooldownTickMs)
        return ((remainingMs + cooldownTickMs - 1) / cooldownTickMs).toInt()
    }

    private fun resumeResendCooldown() {
        cooldownJob?.cancel()
        cooldownJob = viewModelScope.launch {
            while (true) {
                val remaining = remainingCooldownSeconds()
                _uiState.update { it.copy(resendCooldownSeconds = remaining) }
                if (remaining == 0) break
                delay(cooldownTickMs)
            }
            savedStateHandle.remove<Long>(RESEND_COOLDOWN_END_MS)
        }
    }

    private fun clearResendCooldown() {
        cooldownJob?.cancel()
        savedStateHandle.remove<Long>(RESEND_COOLDOWN_END_MS)
        _uiState.update { it.copy(resendCooldownSeconds = 0) }
    }

    fun exitAuthFlow() {
        activeAuthJob?.cancel()
        activeAuthJob = null
        clearResendCooldown()
        savedStateHandle.remove<String>(OTP_EMAIL)
        clearSensitiveInputs()
        _uiState.update {
            it.copy(
                otpEmail = "",
                isSubmittingLogin = false,
                isSendingReset = false,
                isSubmittingSignUp = false,
                isVerifyingOtp = false,
                isResendingOtp = false,
                isUpdatingEmail = false,
                loginEmailError = null,
                loginPasswordError = null,
                loginBannerError = null,
                loginConflict = null,
                showForgotPasswordSheet = false,
                resetEmailError = null,
                resetFeedback = null,
                resetSucceeded = false,
                signUpEmailError = null,
                signUpPasswordError = null,
                signUpBannerError = null,
                signUpConflict = null,
                passwordStrengthScore = 0,
                otpError = null,
                isOtpVerified = false,
                resendCooldownSeconds = 0,
                resendMessage = null,
                resendIsError = false,
                otpConflict = null,
                showChangeEmailSheet = false,
                changeEmailError = null,
            )
        }
    }

    fun clearSensitiveInputs() {
        inMemorySignUpPassword = null
        _uiState.update {
            it.copy(
                loginPassword = "",
                signUpPassword = "",
                passwordStrengthScore = 0,
                otpCode = "",
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        inMemorySignUpPassword = null
        cooldownJob?.cancel()
    }

    companion object {
        private const val OTP_EMAIL = "otpEmail"
        private const val RESEND_COOLDOWN_END_MS = "resendCooldownEndMs"

        const val DEFAULT_COOLDOWN_SECONDS = 45
        const val DEFAULT_TICK_MS = 1_000L

        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                    return AuthViewModel(
                        authManager = CloudAuthManagerProvider.get(context.applicationContext),
                        savedStateHandle = extras.createSavedStateHandle(),
                    ) as T
                }
            }
    }
}
