package com.spendtrack.app

import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.util.Log
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import android.net.Uri
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.spendtrack.app.data.backup.DailyBackupManager
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.notifications.DraftNotificationHelper
import com.spendtrack.app.notifications.SpendWiseNotificationListenerService
import com.spendtrack.app.ui.SpendTrackApp
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.animation.isReducedMotionEnabled
import com.spendtrack.app.reminders.ReminderWorker
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.ui.animation.isReducedMotionEnabled
import com.spendtrack.app.ui.security.BiometricAuthHelper
import com.spendtrack.app.ui.security.BiometricPreferences
import com.spendtrack.app.ui.theme.ThemePreferences
import com.spendtrack.app.ui.theme.resolveSpendTrackColorScheme
import com.spendtrack.app.widget.SpendTrackWidgetUpdater
import com.spendtrack.app.widget.WidgetDateRefreshWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : FragmentActivity() {
    private var reducedMotion by mutableStateOf(false)
    private var biometricEnabled by mutableStateOf(false)
    private var isUnlocked by mutableStateOf(true)
    private lateinit var biometricPrompt: BiometricPrompt
    private lateinit var promptState: AppLockPromptState
    private var promptShowing: Boolean
        get() = promptState.isShowing
        set(value) { promptState.isShowing = value }
    private var restoreBackupUri by mutableStateOf<Uri?>(null)
    private var selectedStatementUris by mutableStateOf<List<Uri>>(emptyList())
    private var widgetAction by mutableStateOf<String?>(null)
    private var draftDeepLinkDraftId by mutableStateOf<Long?>(null)
    private var cardPaymentDeepLinkCardId by mutableStateOf<Long?>(null)
    private var cardPaymentDeepLinkAmountPaise by mutableStateOf<Long?>(null)
    private var deepLinkNotificationId by mutableStateOf<Int?>(null)

    private val restoreBackupLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) restoreBackupUri = uri
    }

    private val statementFilesLauncher = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) selectedStatementUris = uris
    }

    private val createBackupLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            lifecycleScope.launch(Dispatchers.IO) {
                val result = try {
                    val backupJson = BackupRepository(DatabaseProvider.get(applicationContext)).export()
                    Result.success(BackupRepository.writeSafBackupTruncated(contentResolver, uri, backupJson))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    Result.failure(t)
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@MainActivity,
                        if (result.isSuccess) "Backup saved (${result.getOrNull()} bytes)" else "Backup failed: ${result.exceptionOrNull()?.localizedMessage}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val themeMode = ThemePreferences.mode(this)
        val darkTheme = ThemePreferences.isDarkTheme(this, themeMode)
        val trueBlack = ThemePreferences.isTrueBlackEnabled(this)
        setTheme(
            when {
                !darkTheme -> R.style.Theme_SpendTrack_Light
                trueBlack -> R.style.Theme_SpendTrack_TrueBlack
                else -> R.style.Theme_SpendTrack_Dark
            }
        )

        super.onCreate(savedInstanceState)
        promptState = ViewModelProvider(this)[AppLockPromptState::class.java]
        biometricPrompt = BiometricAuthHelper.createPrompt(
            activity = this,
            onPromptShowingChange = { promptShowing = it },
            onErrorResetLock = { if (biometricEnabled) isUnlocked = false },
            onSuccess = {
                if (biometricEnabled) isUnlocked = true
                else setAppLockEnabled(true)
            },
        )

        val launchScheme = resolveSpendTrackColorScheme(
            context = this,
            darkTheme = darkTheme,
            dynamicColor = true,
            trueBlack = trueBlack
        )
        window.setBackgroundDrawable(ColorDrawable(launchScheme.background.toArgb()))

        val barStyle = if (darkTheme) {
            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        } else {
            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashScreenView ->
                if (isReducedMotionEnabled(this)) {
                    splashScreenView.remove()
                } else {
                    splashScreenView.animate()
                        .alpha(0f)
                        .setDuration(180L)
                        .setInterpolator(DecelerateInterpolator())
                        .withEndAction { splashScreenView.remove() }
                        .start()
                }
            }
        }
        if (savedInstanceState == null) {
            consumeLaunchIntent(intent)
        } else {
            widgetAction = savedInstanceState.getString(STATE_WIDGET_ACTION)
            draftDeepLinkDraftId = savedInstanceState.takeIf { it.containsKey(STATE_DRAFT_DEEP_LINK_ID) }?.getLong(STATE_DRAFT_DEEP_LINK_ID)
            cardPaymentDeepLinkCardId = savedInstanceState.takeIf { it.containsKey(STATE_CARD_PAYMENT_CARD_ID) }?.getLong(STATE_CARD_PAYMENT_CARD_ID)
            cardPaymentDeepLinkAmountPaise = savedInstanceState.takeIf { it.containsKey(STATE_CARD_PAYMENT_AMOUNT) }?.getLong(STATE_CARD_PAYMENT_AMOUNT)
            deepLinkNotificationId = savedInstanceState.takeIf { it.containsKey(STATE_DEEP_LINK_NOTIF_ID) }?.getInt(STATE_DEEP_LINK_NOTIF_ID)
        }
        biometricEnabled = BiometricPreferences.isEnabled(this)
        isUnlocked = if (!biometricEnabled) {
            true
        } else {
            savedInstanceState?.getBoolean(STATE_IS_UNLOCKED, false) == true
        }
        if (biometricEnabled) {
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        }
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { File(cacheDir, "pending_backup.json").delete() }
        }
        lifecycleScope.launch(Dispatchers.Default) {
            ReminderWorker.schedule(applicationContext)
            WidgetDateRefreshWorker.schedule(applicationContext)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
        setContent {
            CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
                SpendTrackApp(
                    isAppLocked = biometricEnabled && !isUnlocked,
                    onUnlockRequest = { authenticate(allowDeviceCredential = true) },
                    biometricEnabled = biometricEnabled,
                    onBiometricPreferenceChange = ::updateBiometricPreference,
                    restoreBackupUri = restoreBackupUri,
                    onRestoreBackupUriConsumed = { restoreBackupUri = null },
                    onPickRestoreBackup = ::pickRestoreBackup,
                    onCreateBackup = ::startCreateBackup,
                    selectedStatementUris = selectedStatementUris,
                    onStatementUrisConsumed = { selectedStatementUris = emptyList() },
                    onPickStatementFiles = ::pickStatementFiles,
                    widgetAction = widgetAction,
                    onWidgetActionConsumed = {
                        widgetAction = null
                        draftDeepLinkDraftId = null
                        cardPaymentDeepLinkCardId = null
                        cardPaymentDeepLinkAmountPaise = null
                        deepLinkNotificationId = null
                    },
                    draftDeepLinkDraftId = draftDeepLinkDraftId,
                    cardPaymentDeepLinkCardId = cardPaymentDeepLinkCardId,
                    cardPaymentDeepLinkAmountPaise = cardPaymentDeepLinkAmountPaise,
                    deepLinkNotificationId = deepLinkNotificationId,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        reducedMotion = isReducedMotionEnabled(this)
        SpendWiseNotificationListenerService.requestRebindIfGranted(this)
        SyncCoordinatorProvider.get().requestImmediateSync()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeLaunchIntent(intent)
    }

    private fun consumeLaunchIntent(intent: Intent?) {
        if (intent == null) return
        widgetAction = intent.getStringExtra(DraftNotificationHelper.EXTRA_ACTION)
        val rawDraftId = intent.getLongExtra(DraftNotificationHelper.EXTRA_DRAFT_ID, -1L)
        draftDeepLinkDraftId = if (rawDraftId > 0L) rawDraftId else null
        val rawCardId = intent.getLongExtra(DraftNotificationHelper.EXTRA_CARD_ID, -1L)
        cardPaymentDeepLinkCardId = if (rawCardId > 0L) rawCardId else null
        val rawCardAmount = intent.getLongExtra(DraftNotificationHelper.EXTRA_CARD_AMOUNT_PAISE, -1L)
        cardPaymentDeepLinkAmountPaise = if (rawCardAmount > 0L) rawCardAmount else null
        val rawNotificationId = intent.getIntExtra(DraftNotificationHelper.EXTRA_NOTIFICATION_ID, -1)
        deepLinkNotificationId = if (rawNotificationId > 0) rawNotificationId else null
        intent.removeExtra(DraftNotificationHelper.EXTRA_ACTION)
        intent.removeExtra(DraftNotificationHelper.EXTRA_DRAFT_ID)
        intent.removeExtra(DraftNotificationHelper.EXTRA_CARD_ID)
        intent.removeExtra(DraftNotificationHelper.EXTRA_CARD_AMOUNT_PAISE)
        intent.removeExtra(DraftNotificationHelper.EXTRA_NOTIFICATION_ID)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_IS_UNLOCKED, isUnlocked)
        widgetAction?.let { outState.putString(STATE_WIDGET_ACTION, it) }
        draftDeepLinkDraftId?.let { outState.putLong(STATE_DRAFT_DEEP_LINK_ID, it) }
        cardPaymentDeepLinkCardId?.let { outState.putLong(STATE_CARD_PAYMENT_CARD_ID, it) }
        cardPaymentDeepLinkAmountPaise?.let { outState.putLong(STATE_CARD_PAYMENT_AMOUNT, it) }
        deepLinkNotificationId?.let { outState.putInt(STATE_DEEP_LINK_NOTIF_ID, it) }
    }

    private fun pickRestoreBackup() {
        try {
            restoreBackupLauncher.launch(arrayOf("application/json", "text/plain"))
        } catch (error: Exception) {
            Toast.makeText(this, error.localizedMessage ?: "Unable to open file picker", Toast.LENGTH_LONG).show()
        }
    }

    private fun startCreateBackup() {
        try {
            createBackupLauncher.launch(DailyBackupManager.backupFileName(java.time.LocalDate.now()))
        } catch (error: Exception) {
            Toast.makeText(this, error.localizedMessage ?: "Unable to open save dialog", Toast.LENGTH_LONG).show()
        }
    }

    private fun pickStatementFiles() {
        try {
            statementFilesLauncher.launch(arrayOf("application/pdf"))
        } catch (error: Exception) {
            Toast.makeText(this, error.localizedMessage ?: "Unable to open file picker", Toast.LENGTH_LONG).show()
        }
    }

    override fun onStop() {
        super.onStop()
        ThemePreferences.syncApplicationNightModeIfNeeded(this)
        if (biometricEnabled && !promptShowing && !isChangingConfigurations) isUnlocked = false
    }

    private fun updateBiometricPreference(enabled: Boolean) {
        if (!enabled) {
            setAppLockEnabled(false)
            return
        }
        if (BiometricAuthHelper.availableEnrollmentAuthenticators(this) == null) {
            Toast.makeText(this, "Set up a biometric in device settings first.", Toast.LENGTH_SHORT).show()
            return
        }
        authenticate(allowDeviceCredential = false)
    }

    private fun setAppLockEnabled(enabled: Boolean) {
        BiometricPreferences.setEnabled(this, enabled)
        biometricEnabled = enabled
        isUnlocked = true
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        val context = applicationContext
        privacyScope.launch {
            try {
                DraftNotificationHelper.syncPrivacy(context, allowReFloat = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("MainActivity", "Unable to refresh notification privacy", error)
            } finally {
                SpendTrackWidgetUpdater.updateAll(context)
            }
        }
    }

    private fun authenticate(allowDeviceCredential: Boolean) {
        if (promptShowing) return
        promptShowing = BiometricAuthHelper.authenticate(this, biometricPrompt, allowDeviceCredential)
    }

    private companion object {
        private val privacyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        const val STATE_IS_UNLOCKED = "spendtrack_is_unlocked"
        private const val STATE_WIDGET_ACTION = "spendtrack_widget_action"
        private const val STATE_DRAFT_DEEP_LINK_ID = "spendtrack_draft_deep_link_id"
        private const val STATE_CARD_PAYMENT_CARD_ID = "spendtrack_card_payment_card_id"
        private const val STATE_CARD_PAYMENT_AMOUNT = "spendtrack_card_payment_amount"
        private const val STATE_DEEP_LINK_NOTIF_ID = "spendtrack_deep_link_notif_id"
    }
}

internal class AppLockPromptState : ViewModel() {
    var isShowing = false
}
