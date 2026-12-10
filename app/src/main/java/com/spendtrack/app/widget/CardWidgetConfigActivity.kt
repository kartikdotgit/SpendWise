package com.spendtrack.app.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import com.spendtrack.app.BuildConfig
import com.spendtrack.app.MainActivity
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.animation.isReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.dashboard.CreditCardUsageCalculator
import com.spendtrack.app.domain.money
import com.spendtrack.app.ui.screens.BiometricLockScreen
import com.spendtrack.app.ui.security.BiometricAuthHelper
import com.spendtrack.app.ui.security.BiometricPreferences
import com.spendtrack.app.ui.theme.AppThemeMode
import com.spendtrack.app.ui.theme.SpendTrackTheme
import com.spendtrack.app.ui.theme.ThemePreferences
import kotlinx.coroutines.launch

/** Configuration activity shown when adding or reconfiguring a specific credit card gauge widget. */
class CardWidgetConfigActivity : FragmentActivity() {

    private var reducedMotion by mutableStateOf(false)
    private var appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    private var biometricEnabled by mutableStateOf(false)
    private var isUnlocked by mutableStateOf(true)
    private var promptShowing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setResult(RESULT_CANCELED)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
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

        val initialSelectedCardId = CardWidgetPreferences.getSelectedCardId(this, appWidgetId)

        setContent {
            val themeMode = remember { ThemePreferences.mode(this) }
            val trueBlack = remember { ThemePreferences.isTrueBlackEnabled(this) }
            val darkTheme = when (themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }

            CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
                SpendTrackTheme(darkTheme = darkTheme, trueBlack = trueBlack) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        if (biometricEnabled && !isUnlocked) {
                            BiometricLockScreen(
                                onUnlock = {
                                    if (!promptShowing) {
                                        BiometricAuthHelper.authenticate(
                                            activity = this@CardWidgetConfigActivity,
                                            allowDeviceCredential = true,
                                            onPromptShowingChange = { promptShowing = it },
                                            onErrorResetLock = { if (biometricEnabled) isUnlocked = false },
                                            onSuccess = { isUnlocked = true },
                                        )
                                    }
                                }
                            )
                        } else {
                            val db = remember { DatabaseProvider.get(applicationContext) }
                            val accounts by db.accounts().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
                            val creditCards = remember(accounts) { accounts.filter { it.isCreditCard } }
                            val scope = rememberCoroutineScope()

                            CardWidgetPickerScreen(
                                creditCards = creditCards,
                                initialSelectedCardId = initialSelectedCardId,
                                onSelectCard = { card ->
                                    val appCtx = applicationContext
                                    CardWidgetPreferences.setSelectedCardId(appCtx, appWidgetId, card.id)
                                    scope.launch {
                                        withContext(NonCancellable) {
                                            runCatching {
                                                val manager = GlanceAppWidgetManager(appCtx)
                                                val glanceId = manager.getGlanceIdBy(appWidgetId)
                                                updateAppWidgetState(appCtx, glanceId) { prefs ->
                                                    prefs[SpendTrackCardGaugeWidget.SELECTED_CARD_ID_KEY] = card.id
                                                }
                                                SpendTrackCardGaugeWidget().update(appCtx, glanceId)
                                            }.onFailure {
                                                runCatching { SpendTrackCardGaugeWidget().updateAll(appCtx) }
                                            }
                                        }
                                        val resultValue = Intent().apply {
                                            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                                        }
                                        setResult(RESULT_OK, resultValue)
                                        finish()
                                    }
                                },
                                onOpenSpendTrack = {
                                    startActivity(
                                        Intent(this, MainActivity::class.java).apply {
                                            action = "${BuildConfig.APPLICATION_ID}.widget.accounts"
                                            putExtra("extra_action", "accounts")
                                        }
                                    )
                                    finish()
                                },
                                onCancel = { finish() },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        reducedMotion = isReducedMotionEnabled(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_IS_UNLOCKED, isUnlocked)
    }

    override fun onStop() {
        super.onStop()
        if (biometricEnabled && !promptShowing && !isChangingConfigurations) {
            isUnlocked = false
        }
    }

    private companion object {
        const val STATE_IS_UNLOCKED = "spendtrack_widget_config_unlocked"
    }
}

@Composable
private fun CardWidgetPickerScreen(
    creditCards: List<AccountEntity>,
    initialSelectedCardId: Long?,
    onSelectCard: (AccountEntity) -> Unit,
    onOpenSpendTrack: () -> Unit,
    onCancel: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ExpressiveScreenHeader(
                title = "Choose Credit Card",
                subtitle = "Display usage against the 30% recommended stop",
                onBack = onCancel,
            )
        }

        if (creditCards.isEmpty()) {
            item {
                ExpressiveEmptyStateCard(
                    title = "No credit cards found",
                    message = "Add a credit card with its limit in SpendWise first.",
                    icon = Icons.Outlined.CreditCard,
                )
            }
            item {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                        Text("Cancel")
                    }
                    Button(onClick = onOpenSpendTrack, modifier = Modifier.weight(1f)) {
                        Text("Open SpendWise")
                    }
                }
            }
        } else {
            items(creditCards, key = { it.id }) { card ->
                val summary = remember(card.balancePaise, card.creditLimitPaise) {
                    CreditCardUsageCalculator.calculateForCard(card)
                }
                val isSelected = card.id == initialSelectedCardId
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectCard(card) },
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = card.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (card.maskedNumber.isNotBlank()) {
                                    Text(
                                        text = "••${card.maskedNumber}",
                                        style = MaterialTheme.typography.labelMedium.tabular(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                text = if (summary.hasConfiguredLimit) {
                                    "${money(summary.usedPaise)} used of ${money(summary.limitPaise)} (${summary.utilizationPercentRounded}%)"
                                } else {
                                    "${money(summary.usedPaise)} used · Set limit in Accounts"
                                },
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (summary.hasConfiguredLimit) {
                            Surface(
                                shape = RoundedCornerShape(100),
                                color = if (summary.isOverRecommended) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                },
                            ) {
                                Text(
                                    text = "${summary.utilizationPercentRounded}%",
                                    style = MaterialTheme.typography.labelLarge.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = if (summary.isOverRecommended) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
