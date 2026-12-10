package com.spendtrack.app.ui.profile

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.UserProfile
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.remote.CloudActionResult
import com.spendtrack.app.sync.remote.CloudAuthManager
import com.spendtrack.app.sync.remote.CloudAuthManagerProvider
import com.spendtrack.app.sync.remote.CloudAuthState
import com.spendtrack.app.sync.worker.SyncUiState
import com.spendtrack.app.sync.worker.WorkManagerSyncCoordinator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private data class ProfileBusyFlags(
    val isSyncToggleBusy: Boolean = false,
    val isSigningOut: Boolean = false,
    val isSavingProfile: Boolean = false,
    val profileSaveSucceeded: Boolean = false,
    val isSendingPasswordReset: Boolean = false,
    val feedbackMessage: String? = null,
)

class ProfileViewModel internal constructor(
    private val authManager: CloudAuthManager,
    profileFlow: Flow<UserProfile>,
    syncUiFlow: Flow<SyncUiState>,
    private val triggerSyncNow: () -> Unit,
) : ViewModel() {

    private val busyFlags = MutableStateFlow(ProfileBusyFlags())

    val uiState: StateFlow<ProfileUiState> = combine(
        profileFlow,
        authManager.authState,
        syncUiFlow,
        busyFlags,
    ) { profile, auth, sync, busy ->
        ProfileUiState(
            displayName = profile.displayName,
            authState = auth,
            syncUiState = sync,
            isSyncToggleBusy = busy.isSyncToggleBusy,
            isSigningOut = busy.isSigningOut,
            isSavingProfile = busy.isSavingProfile,
            profileSaveSucceeded = busy.profileSaveSucceeded,
            isSendingPasswordReset = busy.isSendingPasswordReset,
            feedbackMessage = busy.feedbackMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ProfileUiState(authState = authManager.authState.value),
    )

    fun refresh() {
        viewModelScope.launch {
            authManager.refreshState()
        }
    }

    fun setCloudSyncEnabled(enabled: Boolean) {
        if (busyFlags.value.isSyncToggleBusy) return
        busyFlags.update { it.copy(isSyncToggleBusy = true, feedbackMessage = null) }
        viewModelScope.launch {
            authManager.setCloudSyncEnabled(enabled)
            busyFlags.update { it.copy(isSyncToggleBusy = false) }
        }
    }

    fun syncNow() {
        triggerSyncNow()
    }

    fun signOut() {
        if (busyFlags.value.isSigningOut) return
        busyFlags.update { it.copy(isSigningOut = true, feedbackMessage = null) }
        viewModelScope.launch {
            authManager.signOut()
            busyFlags.update {
                it.copy(
                    isSigningOut = false,
                    feedbackMessage = "Signed out. All local data stays safely on your device.",
                )
            }
        }
    }

    fun dismissConflictWarning() {
        viewModelScope.launch {
            authManager.dismissConflictWarning()
        }
    }

    fun saveDisplayName(name: String) {
        if (busyFlags.value.isSavingProfile) return
        busyFlags.update { it.copy(isSavingProfile = true, profileSaveSucceeded = false, feedbackMessage = null) }
        viewModelScope.launch {
            when (val result = authManager.updateDisplayName(name)) {
                is CloudActionResult.Success -> {
                    busyFlags.update {
                        it.copy(
                            isSavingProfile = false,
                            profileSaveSucceeded = true,
                            feedbackMessage = result.note,
                        )
                    }
                }
                is CloudActionResult.Error -> {
                    busyFlags.update {
                        it.copy(
                            isSavingProfile = false,
                            feedbackMessage = result.message,
                        )
                    }
                }
            }
        }
    }

    fun consumeProfileSaveSuccess() {
        busyFlags.update { it.copy(profileSaveSucceeded = false) }
    }

    fun sendPasswordReset() {
        val email = (authManager.authState.value as? CloudAuthState.SignedIn)?.email?.trim()
        if (email.isNullOrBlank() || busyFlags.value.isSendingPasswordReset) return
        busyFlags.update { it.copy(isSendingPasswordReset = true, feedbackMessage = null) }
        viewModelScope.launch {
            when (val result = authManager.resetPasswordForEmail(email)) {
                is CloudActionResult.Success -> {
                    busyFlags.update {
                        it.copy(
                            isSendingPasswordReset = false,
                            feedbackMessage = result.note ?: "Password reset email sent to $email.",
                        )
                    }
                }
                is CloudActionResult.Error -> {
                    busyFlags.update {
                        it.copy(
                            isSendingPasswordReset = false,
                            feedbackMessage = result.message,
                        )
                    }
                }
            }
        }
    }

    fun clearFeedback() {
        busyFlags.update { it.copy(feedbackMessage = null) }
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val appContext = context.applicationContext
                    val database = DatabaseProvider.get(appContext)
                    return ProfileViewModel(
                        authManager = CloudAuthManagerProvider.get(appContext),
                        profileFlow = UserProfilePreferences.observe(appContext),
                        syncUiFlow = WorkManagerSyncCoordinator.observeUiState(appContext, database),
                        triggerSyncNow = {
                            SyncCoordinatorProvider.get().ensurePeriodicScheduled()
                            SyncCoordinatorProvider.get().requestImmediateSync()
                        },
                    ) as T
                }
            }
    }
}
