package com.spendtrack.app.ui.security

import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Shared BiometricPrompt helper for MainActivity and exported activities such as widget configuration.
 * Prefers Class 3 (BIOMETRIC_STRONG) authentication when hardware supports it.
 */
object BiometricAuthHelper {

    internal fun resolveEnrollmentAuthenticators(hasStrong: Boolean, hasWeak: Boolean): Int? = when {
        hasStrong -> BiometricManager.Authenticators.BIOMETRIC_STRONG
        hasWeak -> BiometricManager.Authenticators.BIOMETRIC_WEAK
        else -> null
    }

    internal fun resolvePromptAuthenticators(
        allowDeviceCredential: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT,
        hasStrong: Boolean = true,
    ): Pair<Boolean, Int> {
        val biometric = if (hasStrong) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }
        // AndroidX cannot combine Class 3 biometrics and credentials on API 28–29.
        val authenticators = when {
            !allowDeviceCredential -> biometric
            sdkInt < Build.VERSION_CODES.R -> BiometricManager.Authenticators.BIOMETRIC_WEAK
            else -> biometric or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }
        return allowDeviceCredential to authenticators
    }

    fun availableEnrollmentAuthenticators(context: Context): Int? {
        val manager = BiometricManager.from(context)
        val hasStrong = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
        val hasWeak = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
        return resolveEnrollmentAuthenticators(hasStrong = hasStrong, hasWeak = hasWeak)
    }

    fun authenticate(
        activity: FragmentActivity,
        allowDeviceCredential: Boolean,
        title: String = if (allowDeviceCredential) "Unlock SpendWise" else "Enable biometric authentication",
        subtitle: String = if (allowDeviceCredential) "Authenticate to continue" else "Confirm your identity to enable app lock",
        onPromptShowingChange: (Boolean) -> Unit,
        onErrorResetLock: () -> Unit = {},
        onSuccess: () -> Unit,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val prompt = createPrompt(activity, onPromptShowingChange, onErrorResetLock, onSuccess)
        onPromptShowingChange(true)
        if (!authenticate(activity, prompt, allowDeviceCredential, title, subtitle)) {
            onPromptShowingChange(false)
        }
    }

    fun createPrompt(
        activity: FragmentActivity,
        onPromptShowingChange: (Boolean) -> Unit,
        onErrorResetLock: () -> Unit,
        onSuccess: () -> Unit,
    ): BiometricPrompt =
        BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onPromptShowingChange(false)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onPromptShowingChange(false)
                    onErrorResetLock()
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                        errorCode != BiometricPrompt.ERROR_CANCELED
                    ) {
                        Toast.makeText(activity, errString, Toast.LENGTH_LONG).show()
                    }
                }
            }
        )

    fun authenticate(
        activity: FragmentActivity,
        prompt: BiometricPrompt,
        allowDeviceCredential: Boolean,
        title: String = if (allowDeviceCredential) "Unlock SpendWise" else "Enable biometric authentication",
        subtitle: String = if (allowDeviceCredential) "Authenticate to continue" else "Confirm your identity to enable app lock",
    ): Boolean {
        if (activity.isFinishing || activity.isDestroyed) return false
        val manager = BiometricManager.from(activity)
        val hasStrong = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
        val (useDeviceCredential, authenticators) = resolvePromptAuthenticators(
            allowDeviceCredential = allowDeviceCredential,
            hasStrong = hasStrong,
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
        if (useDeviceCredential && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            @Suppress("DEPRECATION")
            info.setDeviceCredentialAllowed(true)
        } else {
            info.setAllowedAuthenticators(authenticators)
        }
        if (!useDeviceCredential) info.setNegativeButtonText("Cancel")

        return try {
            prompt.authenticate(info.build())
            true
        } catch (error: Exception) {
            Toast.makeText(activity, error.localizedMessage ?: "Unable to open biometric prompt", Toast.LENGTH_LONG).show()
            false
        }
    }
}
