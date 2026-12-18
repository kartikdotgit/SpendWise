package com.spendtrack.app.ui.haptics

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView

enum class SpendTrackHapticEvent {
    CLICK,
    SELECTION,
    CONFIRM,
    REJECT,
}

/**
 * Allows Compose tests or host containers to explicitly override app-wide haptic enablement.
 * When `null` (default), system haptic preference (`HAPTIC_FEEDBACK_ENABLED`) is used.
 */
val LocalHapticsEnabled = compositionLocalOf<Boolean?> { null }

/**
 * Optional test seam for asserting exact haptic events triggered by UI interactions.
 */
val LocalHapticDispatcher = compositionLocalOf<((SpendTrackHapticEvent) -> Unit)?> { null }

class SpendTrackHaptics(
    private val enabled: Boolean = true,
    private val onDispatch: (SpendTrackHapticEvent) -> Unit,
) {
    constructor(
        view: View,
        composeHaptics: HapticFeedback,
        enabled: Boolean = true,
    ) : this(
        enabled = enabled,
        onDispatch = { event -> dispatchToPlatform(view, composeHaptics, event) },
    )

    /** Click feedback for primary action buttons, FAB tap, and icon actions. */
    fun click() = dispatch(SpendTrackHapticEvent.CLICK)

    /** Subtle tactile feedback when switching tabs, selecting chips, snapping carousels, or toggling controls. */
    fun selection() = dispatch(SpendTrackHapticEvent.SELECTION)

    /** Confirmation feedback after a form/financial action succeeds. */
    fun confirm() = dispatch(SpendTrackHapticEvent.CONFIRM)

    /** Subtle tactile feedback when deleting an item, signing out, or rejecting an action. */
    fun reject() = dispatch(SpendTrackHapticEvent.REJECT)

    private fun dispatch(event: SpendTrackHapticEvent) {
        if (!enabled) return
        onDispatch(event)
    }

    companion object {
        @Suppress("DEPRECATION")
        fun isSystemHapticsEnabled(context: Context): Boolean =
            runCatching {
                Settings.System.getInt(
                    context.contentResolver,
                    Settings.System.HAPTIC_FEEDBACK_ENABLED,
                    1,
                ) != 0
            }.getOrDefault(true)

        fun dispatchToPlatform(
            view: View,
            composeHaptics: HapticFeedback,
            event: SpendTrackHapticEvent,
        ) {
            when (event) {
                SpendTrackHapticEvent.CLICK -> {
                    runCatching {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    }.onFailure {
                        composeHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
                SpendTrackHapticEvent.SELECTION -> {
                    runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            view.performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
                        } else {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        }
                    }.onFailure {
                        composeHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
                SpendTrackHapticEvent.CONFIRM -> {
                    runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                        } else {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        }
                    }.onFailure {
                        composeHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }
                SpendTrackHapticEvent.REJECT -> {
                    runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            view.performHapticFeedback(HapticFeedbackConstants.REJECT)
                        } else {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        }
                    }.onFailure {
                        composeHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }
            }
        }
    }
}

@Composable
fun rememberSpendTrackHaptics(): SpendTrackHaptics {
    val context = LocalContext.current
    val view = LocalView.current
    val composeHaptics = LocalHapticFeedback.current
    val localOverride = LocalHapticsEnabled.current
    val customDispatcher = LocalHapticDispatcher.current
    val systemEnabled = remember(context) { SpendTrackHaptics.isSystemHapticsEnabled(context) }
    val effectiveEnabled = localOverride ?: systemEnabled
    return remember(view, composeHaptics, effectiveEnabled, customDispatcher) {
        if (customDispatcher != null) {
            SpendTrackHaptics(enabled = effectiveEnabled, onDispatch = customDispatcher)
        } else {
            SpendTrackHaptics(view = view, composeHaptics = composeHaptics, enabled = effectiveEnabled)
        }
    }
}
