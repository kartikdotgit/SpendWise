package com.spendtrack.app.ui.auth

import androidx.lifecycle.SavedStateHandle
import com.spendtrack.app.data.local.UserProfile
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncMetadataEntity
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.sync.remote.CloudAuthGateway
import com.spendtrack.app.sync.remote.CloudAuthManager
import com.spendtrack.app.sync.remote.CloudAuthState
import com.spendtrack.app.sync.remote.CloudUserIdentity
import com.spendtrack.app.sync.worker.SyncUiState
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.InMemorySharedPreferences
import com.spendtrack.app.testutil.RecordingSyncCoordinator
import com.spendtrack.app.ui.profile.ProfileUiState
import com.spendtrack.app.ui.profile.ProfileViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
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
class AuthAndProfileViewModelsTest {

    private lateinit var db: FakeSpendTrackDatabase
    private lateinit var prefs: InMemorySharedPreferences
    private var mainOverridden = false

    @Before
    fun setUp() {
        SyncCoordinatorProvider.reset()
        db = FakeSpendTrackDatabase()
        prefs = InMemorySharedPreferences()
    }

    @After
    fun tearDown() {
        if (mainOverridden) {
            Dispatchers.resetMain()
            mainOverridden = false
        }
        SyncCoordinatorProvider.reset()
    }

    @Test
    fun authValidation_validatesEmailAndComputesAllFivePasswordStrengthTiers() {
        assertTrue(AuthValidation.isValidEmail("  user+tag@spendtrack.app "))
        assertFalse(AuthValidation.isValidEmail("missing-domain@localhost"))
        assertFalse(AuthValidation.isValidEmail("invalid"))

        assertEquals(0, AuthValidation.computePasswordStrength("12345"))
        assertEquals(1, AuthValidation.computePasswordStrength("abcdef"))
        assertEquals(2, AuthValidation.computePasswordStrength("abcdefgh"))
        assertEquals(2, AuthValidation.computePasswordStrength("abc123"))
        assertEquals(3, AuthValidation.computePasswordStrength("Abc12345"))
        assertEquals(4, AuthValidation.computePasswordStrength("Abcdefgh123!"))
        assertEquals(4, AuthValidation.computePasswordStrength("Ab1!cd2@ef"))

        assertEquals("Too short", AuthUiState(passwordStrengthScore = 0).passwordStrengthLabel)
        assertEquals("Weak", AuthUiState(passwordStrengthScore = 1).passwordStrengthLabel)
        assertEquals("Fair", AuthUiState(passwordStrengthScore = 2).passwordStrengthLabel)
        assertEquals("Good", AuthUiState(passwordStrengthScore = 3).passwordStrengthLabel)
        assertEquals("Strong", AuthUiState(passwordStrengthScore = 4).passwordStrengthLabel)
    }

    @Test
    fun exitAuthFlow_cancelsInFlightLoginAndAllowsRetry() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        mainOverridden = true
        var requestStarted = false
        var requestCancelled = false
        val gateway = TestCloudAuthGateway(onSignIn = { _, _ ->
            requestStarted = true
            try {
                awaitCancellation()
            } finally {
                requestCancelled = true
            }
        })
        val vm = AuthViewModel(CloudAuthManager(prefs = prefs, database = db, gateway = gateway))
        val events = mutableListOf<AuthNavigationEvent>()
        val collector = launch { vm.events.collect { events += it } }

        vm.onLoginEmailChange("user@example.com")
        vm.onLoginPasswordChange("Password123!")
        vm.submitLogin()
        runCurrent()
        assertTrue(requestStarted)
        assertTrue(vm.uiState.value.isSubmittingLogin)

        vm.exitAuthFlow()
        assertFalse(vm.uiState.value.isSubmittingLogin)
        assertEquals("", vm.uiState.value.loginPassword)
        runCurrent()
        assertTrue(requestCancelled)
        assertTrue(events.isEmpty())

        gateway.onSignIn = { email, _ -> CloudUserIdentity("uid-1", email, "User") }
        vm.onLoginPasswordChange("Password123!")
        vm.submitLogin()
        advanceUntilIdle()
        assertEquals(listOf(AuthNavigationEvent.ReturnToProfileAfterAuth), events)
        assertFalse(vm.uiState.value.isSubmittingLogin)
        collector.cancel()
    }

    @Test
    fun restoredOtpStateUsesOriginalCooldownDeadlineAndOmitsCode() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        mainOverridden = true
        val manager = CloudAuthManager(prefs = prefs, database = db, gateway = TestCloudAuthGateway())
        val handle = SavedStateHandle()
        val original = AuthViewModel(manager, savedStateHandle = handle, nowMs = { testScheduler.currentTime })
        original.prepareOtpScreen("user@example.com")
        original.onOtpCodeChange("123456")
        advanceTimeBy(12_000L)
        val restoredHandle = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })
        original.exitAuthFlow()

        val restored = AuthViewModel(manager, savedStateHandle = restoredHandle, nowMs = { testScheduler.currentTime })
        assertEquals("user@example.com", restored.uiState.value.otpEmail)
        assertEquals("", restored.uiState.value.otpCode)
        assertEquals(33, restored.uiState.value.resendCooldownSeconds)
        advanceTimeBy(33_000L)
        runCurrent()
        assertEquals(0, restored.uiState.value.resendCooldownSeconds)
    }

    @Test
    fun authViewModel_executesSignUpOtpChangeEmailResendCooldownAndSignInFlows() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        mainOverridden = true

        val gateway = TestCloudAuthGateway()
        val authManager = CloudAuthManager(
            prefs = prefs,
            database = db,
            gateway = gateway,
        )
        val vm = AuthViewModel(
            authManager = authManager,
            cooldownSeconds = 2,
            cooldownTickMs = 10L,
            nowMs = { testScheduler.currentTime },
        )

        val events = mutableListOf<AuthNavigationEvent>()
        val collector = launch { vm.events.collect { events += it } }

        // Unconfigured guard
        gateway.configured = false
        vm.submitLogin()
        assertFalse(vm.uiState.value.isSupabaseConfigured)
        assertNotNull(vm.uiState.value.loginBannerError)

        gateway.configured = true
        vm.refreshConfigurationState()
        assertTrue(vm.uiState.value.isSupabaseConfigured)

        // Login field validation
        vm.onLoginEmailChange("bad-email")
        vm.onLoginPasswordChange("123")
        vm.submitLogin()
        assertNotNull(vm.uiState.value.loginEmailError)
        assertNotNull(vm.uiState.value.loginPasswordError)

        // Sign-up flow -> EmailConfirmationRequired -> OpenEmailOtp + cooldown
        val longName = "A".repeat(70)
        vm.onSignUpDisplayNameChange(longName)
        assertEquals(60, vm.uiState.value.signUpDisplayName.length)
        vm.onSignUpEmailChange("first@example.com")
        vm.onSignUpPasswordChange("Secret12!")
        assertEquals(3, vm.uiState.value.passwordStrengthScore)

        gateway.onSignUp = { _, _, _ -> null } // triggers EmailConfirmationRequired
        vm.submitSignUp()
        advanceTimeBy(5L) // finish signUp suspend without waiting full cooldown
        assertEquals("", vm.uiState.value.signUpPassword)
        assertEquals("first@example.com", vm.uiState.value.otpEmail)
        assertEquals(AuthNavigationEvent.OpenEmailOtp("first@example.com"), events.last())
        assertTrue(vm.uiState.value.resendCooldownSeconds > 0)

        // Wait for cooldown ticks (2 * 10ms) to finish
        advanceTimeBy(30L)
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.resendCooldownSeconds)

        // Change email re-uses cached in-memory signup password
        vm.openChangeEmailSheet()
        vm.onChangeEmailInput("first@example.com")
        vm.submitChangeEmail()
        assertEquals("Enter a different email address.", vm.uiState.value.changeEmailError)

        var signUpEmailUsed: String? = null
        var signUpPasswordUsed: String? = null
        gateway.onSignUp = { email, pw, _ ->
            signUpEmailUsed = email
            signUpPasswordUsed = pw
            null
        }
        vm.onChangeEmailInput("second@example.com")
        vm.submitChangeEmail()
        advanceTimeBy(30L)
        advanceUntilIdle()
        assertEquals("second@example.com", signUpEmailUsed)
        assertEquals("Secret12!", signUpPasswordUsed)
        assertEquals("second@example.com", vm.uiState.value.otpEmail)

        // Resend OTP works after cooldown ends
        vm.resendOtp()
        advanceTimeBy(30L)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.resendIsError)
        assertNotNull(vm.uiState.value.resendMessage)

        // OTP code filters digits & caps at 6 -> verify authenticates & emits ReturnToProfileAfterAuth
        vm.onOtpCodeChange("12ab34cd5678")
        assertEquals("123456", vm.uiState.value.otpCode)
        gateway.onVerifyEmailOtp = { email, _ -> CloudUserIdentity("uid-1", email, "Kartik") }
        vm.submitOtpVerification()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isOtpVerified)
        assertEquals("", vm.uiState.value.otpCode)
        assertEquals(AuthNavigationEvent.ReturnToProfileAfterAuth, events.last())

        // Cross-account conflict on subsequent login
        gateway.onSignIn = { email, _ -> CloudUserIdentity("uid-2", email, "Other") }
        vm.onLoginEmailChange("other@example.com")
        vm.onLoginPasswordChange("Password123!")
        vm.submitLogin()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.loginConflict)
        assertEquals("", vm.uiState.value.loginPassword)

        // Password reset & unconfirmed login redirect
        vm.openForgotPasswordSheet()
        assertEquals("other@example.com", vm.uiState.value.resetEmail)
        vm.submitPasswordReset()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.resetSucceeded)
        vm.dismissForgotPasswordSheet()
        assertFalse(vm.uiState.value.showForgotPasswordSheet)

        // exitAuthFlow wipes errors and cached inputs
        vm.openUnconfirmedEmailOtpFromLogin()
        advanceUntilIdle()
        assertEquals(AuthNavigationEvent.OpenEmailOtp("other@example.com"), events.last())
        vm.onChangeEmailInput("fresh@example.com")
        vm.submitChangeEmail() // inMemorySignUpPassword was cleared -> ReturnToSignUp
        advanceUntilIdle()
        assertEquals(AuthNavigationEvent.ReturnToSignUp("fresh@example.com"), events.last())

        vm.exitAuthFlow()
        assertNull(vm.uiState.value.loginConflict)
        assertEquals(0, vm.uiState.value.resendCooldownSeconds)

        collector.cancel()
    }

    @Test
    fun userProfilePreferencesAndProfileViewModel_manageProfileSyncAndSignOut() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        mainOverridden = true

        // UserProfilePreferences internal SharedPreferences operations & initials rules
        val saved = UserProfilePreferences.setDisplayName(prefs, "  Kartik   Sharma  ", nowEpochMs = 12345L)
        assertEquals("Kartik Sharma", saved.displayName)
        assertEquals(12345L, saved.updatedAtEpochMs)
        assertEquals("KS", saved.initials)
        assertEquals("Kartik Sharma", UserProfilePreferences.read(prefs).resolvedDisplayName)
        assertEquals("KA", UserProfilePreferences.initialsFor("Kartik", "a@b.com"))
        assertEquals("A", UserProfilePreferences.initialsFor("", "alex@example.com"))
        assertEquals("SW", UserProfilePreferences.initialsFor("   ", null))

        assertFalse(UserProfilePreferences.isAmountsHidden(prefs))
        UserProfilePreferences.setAmountsHidden(prefs, true)
        assertTrue(UserProfilePreferences.isAmountsHidden(prefs))

        // ProfileViewModel integration with CloudAuthManager + streams
        val profileFlow = MutableStateFlow(UserProfile(displayName = ""))
        val syncUiFlow = MutableStateFlow(SyncUiState())
        var syncRequests = 0

        val coordinator = RecordingSyncCoordinator(enabled = false)
        SyncCoordinatorProvider.set(coordinator)

        var resetRequestedForEmail: String? = null
        val gateway = TestCloudAuthGateway(
            onSignIn = { email, _ -> CloudUserIdentity("uid-1", email, "Kartik Sharma") },
            onUpdateDisplayName = { newName -> profileFlow.value = UserProfile(newName) },
            onResetPassword = { email -> resetRequestedForEmail = email },
        )
        val authManager = CloudAuthManager(
            prefs = prefs,
            database = db,
            gateway = gateway,
            onSaveLocalDisplayName = { name -> profileFlow.value = UserProfile(name) },
            onSeedLocalDisplayName = { name ->
                if (!name.isNullOrBlank()) profileFlow.value = UserProfile(name)
            },
        )
        db.syncMetadata().upsert(SyncMetadataEntity(SyncTables.ACCOUNTS, lastServerUpdatedAt = 99L))

        val vm = ProfileViewModel(
            authManager = authManager,
            profileFlow = profileFlow,
            syncUiFlow = syncUiFlow,
            triggerSyncNow = { syncRequests++ },
        )

        val collectJob = launch { vm.uiState.collect {} }
        assertEquals("Local Profile", vm.uiState.value.resolvedDisplayName)

        // Password reset ignored while signed out
        vm.sendPasswordReset()
        advanceUntilIdle()
        assertNull(vm.uiState.value.feedbackMessage)

        // Sign in via manager and refresh ViewModel state
        authManager.signIn("kartik@example.com", "pw1234")
        advanceUntilIdle()
        val signedInState: ProfileUiState = vm.uiState.value
        assertTrue(signedInState.authState is CloudAuthState.SignedIn)
        assertEquals("kartik@example.com", signedInState.signedInEmail)
        assertEquals("KS", signedInState.initials)

        vm.syncNow()
        assertEquals(1, syncRequests)

        vm.setCloudSyncEnabled(false)
        advanceUntilIdle()
        assertEquals(CloudAuthState.Disabled, vm.uiState.value.authState)

        vm.setCloudSyncEnabled(true)
        advanceUntilIdle()

        vm.saveDisplayName("Rohan Das")
        advanceUntilIdle()
        assertEquals("Rohan Das", vm.uiState.value.displayName)

        vm.sendPasswordReset()
        advanceUntilIdle()
        assertEquals("kartik@example.com", resetRequestedForEmail)
        assertEquals(
            "Password reset instructions sent if an account exists for that email.",
            vm.uiState.value.feedbackMessage,
        )

        vm.clearFeedback()
        advanceUntilIdle()
        assertNull(vm.uiState.value.feedbackMessage)

        vm.signOut()
        advanceUntilIdle()
        assertTrue(db.syncMetadata().getAll().isEmpty())
        assertTrue(vm.uiState.value.feedbackMessage?.contains("Signed out") == true)

        collectJob.cancel()
    }

    private class TestCloudAuthGateway(
        var configured: Boolean = true,
        var currentUserValue: CloudUserIdentity? = null,
        var onSignIn: suspend (String, String) -> CloudUserIdentity = { email, _ ->
            CloudUserIdentity("uid-1", email, "User")
        },
        var onSignUp: suspend (String, String, String?) -> CloudUserIdentity? = { email, _, name ->
            CloudUserIdentity("uid-1", email, name)
        },
        var onVerifyEmailOtp: suspend (String, String) -> CloudUserIdentity = { email, _ ->
            CloudUserIdentity("uid-1", email, "User")
        },
        var onResendSignupOtp: suspend (String) -> Unit = {},
        var onResetPassword: suspend (String) -> Unit = {},
        var onUpdateDisplayName: suspend (String) -> Unit = {},
        var onSignOut: suspend () -> Unit = {},
    ) : CloudAuthGateway {
        override fun isConfigured(): Boolean = configured
        override suspend fun currentUser(allowWhileDisabled: Boolean): CloudUserIdentity? = currentUserValue
        override suspend fun signIn(email: String, password: String): CloudUserIdentity =
            onSignIn(email, password).also { currentUserValue = it }
        override suspend fun signUp(email: String, password: String, displayName: String?): CloudUserIdentity? =
            onSignUp(email, password, displayName).also { if (it != null) currentUserValue = it }
        override suspend fun verifyEmailOtp(email: String, token: String): CloudUserIdentity =
            onVerifyEmailOtp(email, token).also { currentUserValue = it }
        override suspend fun resendSignupOtp(email: String) = onResendSignupOtp(email)
        override suspend fun resetPasswordForEmail(email: String) = onResetPassword(email)
        override suspend fun updateDisplayName(displayName: String) = onUpdateDisplayName(displayName)
        override suspend fun signOut() {
            currentUserValue = null
            onSignOut()
        }
    }
}
