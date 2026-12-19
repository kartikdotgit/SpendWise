package com.spendtrack.app.widget

import android.content.Context
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.ui.security.BiometricPreferences
import kotlinx.coroutines.CancellationException

internal sealed interface ReviewDraftsUiState {
    data class Pending(
        val count: Int,
        val draftId: Long,
        val label: String,
        val amountPaise: Long,
        val amountsHidden: Boolean = false,
    ) : ReviewDraftsUiState

    data object Empty : ReviewDraftsUiState
    data object Locked : ReviewDraftsUiState
    data object Unavailable : ReviewDraftsUiState
}

internal suspend fun loadReviewDrafts(context: Context): ReviewDraftsUiState {
    if (BiometricPreferences.isEnabled(context)) return ReviewDraftsUiState.Locked
    val genBefore = UserProfilePreferences.currentPrivacyGeneration()
    val hiddenBefore = UserProfilePreferences.isAmountsHidden(context)
    val state = try {
        val latest = DatabaseProvider.get(context).pendingTransactions().getPendingDraftSummary()
        if (latest == null) ReviewDraftsUiState.Empty else ReviewDraftsUiState.Pending(
            count = latest.pendingCount,
            draftId = latest.draftId,
            label = latest.label,
            amountPaise = latest.amountPaise,
            amountsHidden = hiddenBefore || UserProfilePreferences.isAmountsHidden(context),
        )
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        ReviewDraftsUiState.Unavailable
    }
    if (BiometricPreferences.isEnabled(context)) return ReviewDraftsUiState.Locked
    val genAfter = UserProfilePreferences.currentPrivacyGeneration()
    val hiddenAfter = UserProfilePreferences.isAmountsHidden(context)
    // Fail closed if any privacy or lock preference toggled while the DB query was in flight.
    return if ((hiddenAfter || genBefore != genAfter) && state is ReviewDraftsUiState.Pending) {
        state.copy(amountsHidden = true)
    } else {
        state
    }
}
