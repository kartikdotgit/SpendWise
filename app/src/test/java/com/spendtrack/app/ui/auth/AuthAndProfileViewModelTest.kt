package com.spendtrack.app.ui.auth

import com.spendtrack.app.data.local.UserProfile
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.sync.SyncPreferences
import com.spendtrack.app.sync.remote.CloudAuthAndClientTest
import com.spendtrack.app.sync.remote.CloudAuthGateway
import com.spendtrack.app.sync.remote.CloudAuthManager
import com.spendtrack.app.sync.remote.CloudAuthState
import com.spendtrack.app.sync.remote.CloudUserIdentity
import com.spendtrack.app.sync.worker.SyncUiState
import com.spendtrack.app.ui.profile.ProfileLocalStatus
import com.spendtrack.app.ui.profile.ProfileViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthAndProfileViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun authValidation_emailAndPasswordStrengthRules() {
        assertTrue(AuthValidation.isValidEmail("kartik@example.com"))
        assertTrue(AuthValidation.isValidEmail("  user.name+tag@sub.domain.in  "))
        assertFalse(AuthValidation.isValidEmail("not-an-email"))
        assertFalse(AuthValidation.isValidEmail("user@domain"))

        assertEquals(0, AuthValidation.computePasswordStrength("12345"))
        assertEquals(1, AuthValidation.computePasswordStrength("abcdef"))
        assertEquals(2, AuthValidation.computePasswordStrength("abcdefgh"))
        assertEquals(3, AuthValidation.computePasswordStrength("Abcdef12"))
        assertEquals(4, AuthValidation.computePasswordStrength("StrongPass!234"))
    }

    @Test
    fun userProfilePreferences_initialsAndLocalStorage() {
        val prefs = CloudAuthAndClientTest.fakePrefs(mutableMapOf())

        assertEquals(UserProfile("", 0L), UserProfilePreferences.read(prefs))
        val updated = UserProfilePreferences.setDisplayName(prefs, "  Kartik   Deshpande  ", 1234L)
        assertEquals("Kartik Deshpande", updated.displayName)
        assertEquals(1234L, updated.updatedAtEpochMs)
        assertEquals("KD", UserProfilePreferences.initialsFor("Kartik Deshpande", null))
        assertEquals("KA", UserProfilePreferences.initialsFor("Kartik", null))
        assertEquals("K", UserProfilePreferences.initialsFor("", "kartik@example.com"))
        assertEquals("SW", UserProfilePreferences.initialsFor("", null))
    }

    @Test
    fun authViewModel_handlesUnconfiguredSupabaseSafely() = runTest(testDispatcher) {
        val manager = CloudAuthManager(
            prefs = CloudAuthAndClientTest.fakePrefs(mutableMapOf()),
            database = CloudAuthAndClientTest.fakeDb(mutableListOf(), mutableListOf()),
            gateway = StubGateway(configured = false),
        )
        val vm = AuthViewModel(manager)
        assertFalse(vm.uiState.value.isSupabaseConfigured)

        vm.onLoginEmailChange("user@example.com")
        vm.onLoginPasswordChange("secret123")
        vm.submitLogin()
        runCurrent()

        assertNotNull(vm.uiState.value.loginBannerError)
        assertFalse(vm.uiState.value.isSubmittingLogin)
    }

    @Test
    fun authViewModel_loginValidationSuccessAndPasswordReset() = runTest(testDispatcher) {
        val resetTargets = mutableListOf<String>()
        val manager = CloudAuthManager(
            prefs = CloudAuthAndClientTest.fakePrefs(mutableMapOf()),
            database = CloudAuthAndClientTest.fakeDb(mutableListOf(), mutableListOf()),
            gateway = StubGateway(
                onResetPassword = { email -> resetTargets += email },
            ),
        )
        val vm = AuthViewModel(manager)
        val events = mutableListOf<AuthNavigationEvent>()
        val job = vm.events.onEach { events += it }.launchIn(this)

        // Invalid inputs show inline errors without calling gateway
        vm.onLoginEmailChange("bad")
        vm.onLoginPasswordChange("123")
        vm.submitLogin()
        assertNotNull(vm.uiState.value.loginEmailError)
        assertNotNull(vm.uiState.value.loginPasswordError)

        // Password reset sheet prefills email and succeeds
        vm.onLoginEmailChange("kartik@example.com")
        vm.openForgotPasswordSheet()
        assertTrue(vm.uiState.value.showForgotPasswordSheet)
        assertEquals("kartik@example.com", vm.uiState.value.resetEmail)
        vm.submitPasswordReset()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.resetSucceeded)
        assertEquals(listOf("kartik@example.com"), resetTargets)
        vm.dismissForgotPasswordSheet()

        // Valid login clears plain-text password and emits ReturnToProfileAfterAuth
        vm.onLoginPasswordChange("Secret123!")
        vm.submitLogin()
        advanceUntilIdle()
        assertEquals("", vm.uiState.value.loginPassword)
        assertEquals(listOf(AuthNavigationEvent.ReturnToProfileAfterAuth), events)

        job.cancel()
    }

    @Test
    fun authViewModel_signUpOtpCooldownResendChangeEmailAndVerification() = runTest(testDispatcher) {
        val signUpCalls = mutableListOf<Triple<String, String, String?>>()
        val resendCalls = mutableListOf<String>()
        val manager = CloudAuthManager(
            prefs = CloudAuthAndClientTest.fakePrefs(mutableMapOf()),
            database = CloudAuthAndClientTest.fakeDb(mutableListOf(), mutableListOf()),
            gateway = StubGateway(
                onSignUp = { email, pass, name ->
                    signUpCalls += Triple(email, pass, name)
                    null // Require email confirmation OTP
                },
                onResendOtp = { email -> resendCalls += email },
                onVerifyOtp = { email, token ->
                    require(token == "246810") { "Invalid code" }
                    CloudUserIdentity("uid-verified", email, "Kartik")
                },
            ),
        )
        val vm = AuthViewModel(manager, cooldownSeconds = 3, cooldownTickMs = 1_000L)
        val events = mutableListOf<AuthNavigationEvent>()
        val job = vm.events.onEach { events += it }.launchIn(this)

        vm.onSignUpDisplayNameChange("Kartik")
        vm.onSignUpEmailChange("first@example.com")
        vm.onSignUpPasswordChange("StrongPass1!")
        assertEquals(4, vm.uiState.value.passwordStrengthScore)

        vm.submitSignUp()
        runCurrent()

        // Routes to Email OTP, clears signUpPassword from UiState, starts 3s cooldown
        assertEquals(listOf(AuthNavigationEvent.OpenEmailOtp("first@example.com")), events)
        assertEquals("", vm.uiState.value.signUpPassword)
        assertEquals("first@example.com", vm.uiState.value.otpEmail)
        assertEquals(3, vm.uiState.value.resendCooldownSeconds)

        // Resend is blocked while cooldown is active
        vm.resendOtp()
        runCurrent()
        assertTrue(resendCalls.isEmpty())

        // Advance past cooldown -> resend becomes available and succeeds
        advanceTimeBy(3_500L)
        runCurrent()
        assertEquals(0, vm.uiState.value.resendCooldownSeconds)
        vm.resendOtp()
        runCurrent()
        assertEquals(listOf("first@example.com"), resendCalls)
        assertEquals(3, vm.uiState.value.resendCooldownSeconds)

        // Change email on OTP screen re-submits signUp using cached in-memory password
        vm.openChangeEmailSheet()
        vm.onChangeEmailInput("second@example.com")
        vm.submitChangeEmail()
        runCurrent()
        assertFalse(vm.uiState.value.showChangeEmailSheet)
        assertEquals("second@example.com", vm.uiState.value.otpEmail)
        assertEquals(2, signUpCalls.size)
        assertEquals("second@example.com", signUpCalls[1].first)
        assertEquals("StrongPass1!", signUpCalls[1].second)

        // Wrong OTP sets inline error; valid OTP verifies, clears code, and returns to Profile
        vm.onOtpCodeChange("000000")
        vm.submitOtpVerification()
        runCurrent()
        assertNotNull(vm.uiState.value.otpError)

        vm.onOtpCodeChange("246810")
        vm.submitOtpVerification()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isOtpVerified)
        assertEquals("", vm.uiState.value.otpCode)
        assertTrue(events.last() == AuthNavigationEvent.ReturnToProfileAfterAuth)

        job.cancel()
    }

    @Test
    fun profileViewModel_combinesLocalAndCloudSyncStateAndPreservesLocalDataOnSignOut() = runTest(testDispatcher) {
        val prefs = CloudAuthAndClientTest.fakePrefs(mutableMapOf())
        val db = CloudAuthAndClientTest.fakeDb(mutableListOf(), mutableListOf())
        val profileFlow = MutableStateFlow(UserProfile("Kartik", 100L))
        val syncFlow = MutableStateFlow(SyncUiState(pendingCount = 2, lastSyncedAtEpochMs = 5000L))
        val accountsCountFlow = MutableStateFlow(4)
        val draftCountFlow = MutableStateFlow(1)
        var syncTriggered = 0

        val manager = CloudAuthManager(
            prefs = prefs,
            database = db,
            gateway = StubGateway(
                onSignIn = { email, _ -> CloudUserIdentity("uid-1", email, "Kartik") },
            ),
            onSaveLocalDisplayName = { name -> profileFlow.value = UserProfile(name, 200L) },
        )
        manager.signIn("kartik@example.com", "secret123")

        val vm = ProfileViewModel(
            authManager = manager,
            profileFlow = profileFlow,
            syncUiFlow = syncFlow,
            accountCountFlow = accountsCountFlow,
            pendingDraftCountFlow = draftCountFlow,
            readLocalStatus = {
                ProfileLocalStatus(
                    biometricEnabled = true,
                    notificationAccessGranted = true,
                    autoDraftEnabled = true,
                )
            },
            triggerSyncNow = { syncTriggered += 1 },
        )

        val collected = mutableListOf<com.spendtrack.app.ui.profile.ProfileUiState>()
        val collectJob = vm.uiState.onEach { collected += it }.launchIn(this)
        runCurrent()

        val active = vm.uiState.value
        assertEquals("Kartik", active.resolvedDisplayName)
        assertEquals("kartik@example.com", active.signedInEmail)
        assertEquals(4, active.accountCount)
        assertEquals(2, active.syncUiState.pendingCount)
        assertTrue(active.biometricEnabled)
        assertTrue(active.notificationAccessGranted)

        vm.syncNow()
        assertEquals(1, syncTriggered)

        vm.signOut()
        advanceUntilIdle()
        assertEquals(CloudAuthState.Disabled, vm.uiState.value.authState)
        assertFalse(SyncPreferences.isCloudSyncEnabled(prefs))
        // Local profile & account count remain intact
        assertEquals("Kartik", vm.uiState.value.resolvedDisplayName)
        assertEquals(4, vm.uiState.value.accountCount)
        assertNull(vm.uiState.value.signedInEmail)

        collectJob.cancel()
    }

    private class StubGateway(
        private val configured: Boolean = true,
        private val onSignIn: suspend (String, String) -> CloudUserIdentity = { email, _ ->
            CloudUserIdentity("uid-1", email)
        },
        private val onSignUp: suspend (String, String, String?) -> CloudUserIdentity? = { email, _, name ->
            CloudUserIdentity("uid-1", email, name)
        },
        private val onVerifyOtp: suspend (String, String) -> CloudUserIdentity = { email, _ ->
            CloudUserIdentity("uid-1", email)
        },
        private val onResendOtp: suspend (String) -> Unit = {},
        private val onResetPassword: suspend (String) -> Unit = {},
    ) : CloudAuthGateway {
        override fun isConfigured(): Boolean = configured
        override suspend fun currentUser(allowWhileDisabled: Boolean): CloudUserIdentity? = null
        override suspend fun signIn(email: String, password: String): CloudUserIdentity = onSignIn(email, password)
        override suspend fun signUp(email: String, password: String, displayName: String?): CloudUserIdentity? =
            onSignUp(email, password, displayName)
        override suspend fun verifyEmailOtp(email: String, token: String): CloudUserIdentity =
            onVerifyOtp(email, token)
        override suspend fun resendSignupOtp(email: String) = onResendOtp(email)
        override suspend fun resetPasswordForEmail(email: String) = onResetPassword(email)
        override suspend fun updateDisplayName(displayName: String) = Unit
        override suspend fun signOut() = Unit
    }
}
