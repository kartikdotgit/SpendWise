package com.spendtrack.app.ui.profile

import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.sync.remote.CloudAuthState
import com.spendtrack.app.sync.worker.SyncUiState

data class ProfileUiState(
    val displayName: String = "",
    val authState: CloudAuthState = CloudAuthState.Disabled,
    val syncUiState: SyncUiState = SyncUiState(),
    val isSyncToggleBusy: Boolean = false,
    val isSigningOut: Boolean = false,
    val isSavingProfile: Boolean = false,
    val profileSaveSucceeded: Boolean = false,
    val isSendingPasswordReset: Boolean = false,
    val feedbackMessage: String? = null,
) {
    val resolvedDisplayName: String
        get() = displayName.trim().ifEmpty { "Local Profile" }

    val signedInEmail: String?
        get() = (authState as? CloudAuthState.SignedIn)?.email

    val initials: String
        get() = UserProfilePreferences.initialsFor(displayName, signedInEmail)
}
