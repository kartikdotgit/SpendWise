package com.spendtrack.app.ui.profile

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.UserProfile
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.notifications.NotificationAutoDraftPreferences
import com.spendtrack.app.notifications.NotificationDraftRepository
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.remote.CloudActionResult
import com.spendtrack.app.sync.remote.CloudAuthManager
import com.spendtrack.app.sync.remote.CloudAuthManagerProvider
import com.spendtrack.app.sync.remote.CloudAuthState
import com.spendtrack.app.sync.worker.SyncUiState
import com.spendtrack.app.sync.worker.WorkManagerSyncCoordinator
import com.spendtrack.app.ui.security.BiometricPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class ProfileLocalStatus(
    val biometricEnabled: Boolean = false,
    val notificationAccessGranted: Boolean = false,
    val autoDraftEnabled: Boolean = true,
)

private data class ProfileBusyFlags(
    val isSyncToggleBusy: Boolean = false,
    val isSigningOut: Boolean = false,
    val isSavingProfile: Boolean = false,
    val feedbackMessage: String? = null,
)

class ProfileViewModel internal constructor(
    private val authManager: CloudAuthManager,
    profileFlow: Flow<UserProfile>,
    syncUiFlow: Flow<SyncUiState>,
    accountCountFlow: Flow<Int>,
    pendingDraftCountFlow: Flow<Int>,
    private val readLocalStatus: () -> ProfileLocalStatus,
    private val triggerSyncNow: () -> Unit,
) : ViewModel() {

    private val localStatus = MutableStateFlow(readLocalStatus())
    private val busyFlags = MutableStateFlow(ProfileBusyFlags())

    val uiState: StateFlow<ProfileUiState> = combine(
        combine(profileFlow, authManager.authState, syncUiFlow) { profile, auth, sync ->
            Triple(profile, auth, sync)
        },
        combine(accountCountFlow, pendingDraftCountFlow, localStatus, busyFlags) { accounts, drafts, local, busy ->
            Quadruple(accounts, drafts, local, busy)
        },
    ) { (profile, auth, sync), (accounts, drafts, local, busy) ->
        ProfileUiState(
            displayName = profile.displayName,
            authState = auth,
            syncUiState = sync,
            accountCount = accounts,
            biometricEnabled = local.biometricEnabled,
            notificationAccessGranted = local.notificationAccessGranted,
            autoDraftEnabled = local.autoDraftEnabled,
            pendingDraftCount = drafts,
            isSyncToggleBusy = busy.isSyncToggleBusy,
            isSigningOut = busy.isSigningOut,
            isSavingProfile = busy.isSavingProfile,
            feedbackMessage = busy.feedbackMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ProfileUiState(authState = authManager.authState.value),
    )

    fun refresh() {
        localStatus.value = readLocalStatus()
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
        authManager.dismissConflictWarning()
    }

    fun saveDisplayName(name: String) {
        if (busyFlags.value.isSavingProfile) return
        busyFlags.update { it.copy(isSavingProfile = true, feedbackMessage = null) }
        viewModelScope.launch {
            when (val result = authManager.updateDisplayName(name)) {
                is CloudActionResult.Success -> {
                    busyFlags.update {
                        it.copy(
                            isSavingProfile = false,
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

    fun clearFeedback() {
        busyFlags.update { it.copy(feedbackMessage = null) }
    }

    private data class Quadruple<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
    )

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val appContext = context.applicationContext
                    val database = DatabaseProvider.get(appContext)
                    val financeRepo = FinanceRepository(database)
                    val draftRepo = NotificationDraftRepository(appContext, database)
                    return ProfileViewModel(
                        authManager = CloudAuthManagerProvider.get(appContext),
                        profileFlow = UserProfilePreferences.observe(appContext),
                        syncUiFlow = WorkManagerSyncCoordinator.observeUiState(appContext, database),
                        accountCountFlow = financeRepo.accounts.map { it.size },
                        pendingDraftCountFlow = draftRepo.pendingCount,
                        readLocalStatus = {
                            ProfileLocalStatus(
                                biometricEnabled = BiometricPreferences.isEnabled(appContext),
                                notificationAccessGranted = NotificationAutoDraftPreferences.isNotificationAccessGranted(appContext),
                                autoDraftEnabled = NotificationAutoDraftPreferences.isAutoDraftEnabled(appContext),
                            )
                        },
                        triggerSyncNow = {
                            SyncCoordinatorProvider.get().ensurePeriodicScheduled()
                            SyncCoordinatorProvider.get().requestImmediateSync()
                        },
                    ) as T
                }
            }
    }
}
