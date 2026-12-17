package com.spendtrack.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.components.ExpressiveConfirmationDialog
import com.spendtrack.app.ui.haptics.LocalHapticsEnabled
import com.spendtrack.app.ui.screens.AboutScreen
import com.spendtrack.app.ui.screens.AddLoanScreen
import com.spendtrack.app.ui.screens.LoansOwed
import com.spendtrack.app.ui.screens.PersonLedgerDetailScreen
import com.spendtrack.app.ui.screens.Settings
import com.spendtrack.app.ui.theme.AppThemeMode
import com.spendtrack.app.ui.theme.SpendTrackTheme
import com.spendtrack.app.ui.update.AppUpdateCheckController
import com.spendtrack.app.ui.update.AppUpdateFetchResponse
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * Generates physical-device verification screenshots across Stages 2 through 8
 * using synthetic fixtures only, gated by `-e captureDir <subdir>`.
 */
@RunWith(AndroidJUnit4::class)
class UiStages2To8CaptureTest {

    @get:Rule
    val compose = createComposeRule()

    private val today = LocalDate.now().toEpochDay()

    private val sampleLoans = listOf(
        LoanEntity(
            id = 1L,
            name = "HDFC Home Loan",
            originalPrincipalPaise = 25_00_000_00L,
            currentOutstandingPaise = 18_50_000_00L,
            interestRateBps = 850,
            emiPaise = 24_500_00L,
            nextDueEpochDay = today + 5L,
            remainingTenureMonths = 120,
            principalPaidPaise = 6_50_000_00L,
            interestPaidPaise = 1_20_000_00L,
            includeInNetWorth = true,
        ),
        LoanEntity(
            id = 2L,
            name = "Car Loan",
            originalPrincipalPaise = 8_00_000_00L,
            currentOutstandingPaise = 3_20_000_00L,
            interestRateBps = 925,
            emiPaise = 16_800_00L,
            nextDueEpochDay = today + 12L,
            remainingTenureMonths = 24,
            principalPaidPaise = 4_80_000_00L,
            interestPaidPaise = 45_000_00L,
            includeInNetWorth = false,
        ),
    )

    private val sampleOwed = listOf(
        OwedEntity(
            id = 11L,
            personName = "Rohan Sharma",
            amountPaise = 4_250_00L,
            originalAmountPaise = 5_000_00L,
            repaidAmountPaise = 750_00L,
            direction = OwedDirection.OWED_TO_ME,
            note = "Goa flight split",
            sourceTransactionId = 101L,
            dateEpochDay = today - 2L,
        ),
        OwedEntity(
            id = 12L,
            personName = "Ananya Venkatesh",
            amountPaise = 1_800_00L,
            originalAmountPaise = 1_800_00L,
            repaidAmountPaise = 0L,
            direction = OwedDirection.I_OWE,
            note = "Concert tickets",
            dateEpochDay = today - 1L,
        ),
    )

    @Test
    fun captureStage2To8RepresentativeScreens() {
        var screen by mutableStateOf("ledger")
        var darkTheme by mutableStateOf(true)
        var trueBlack by mutableStateOf(true)
        var fontScale by mutableStateOf(1.0f)

        val rohanSummary = PersonalLedgerCalculator.consolidateByPerson(listOf(sampleOwed.first())).single()
        val updateAvailableController = AppUpdateCheckController(
            installedVersionRaw = "3.0.2",
            isOnline = { true },
            fetchLatestRelease = {
                AppUpdateFetchResponse.HttpSuccess(
                    """{"tag_name": "v3.1.0", "name": "SpendWise v3.1.0", "draft": false}"""
                )
            },
            ioDispatcher = Dispatchers.Unconfined,
        )
        val unableToCheckController = AppUpdateCheckController(
            installedVersionRaw = "3.0.2",
            isOnline = { true },
            fetchLatestRelease = { AppUpdateFetchResponse.HttpError(503, "Unavailable") },
            ioDispatcher = Dispatchers.Unconfined,
        )

        compose.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalReducedMotion provides true,
                LocalHapticsEnabled provides true,
                LocalDensity provides Density(baseDensity.density, fontScale = fontScale),
            ) {
                SpendTrackTheme(darkTheme = darkTheme, dynamicColor = false, trueBlack = trueBlack) {
                    Box(Modifier.requiredWidth(360.dp).fillMaxSize()) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            when (screen) {
                                "ledger" -> LoansOwed(
                                    loans = sampleLoans,
                                    owed = sampleOwed,
                                    accounts = UiScreenshotFixtures.accounts,
                                    transactions = UiScreenshotFixtures.transactions,
                                    bottomContentPadding = 96.dp,
                                    onEditLoan = {},
                                    onRepayLoan = { _, _, _ -> },
                                    onOpenPersonLedger = {},
                                    onSquareOffPerson = {},
                                    onSettings = {},
                                    amountsHiddenOverride = false,
                                )
                                "person_detail" -> PersonLedgerDetailScreen(
                                    summary = rohanSummary,
                                    personId = 1L,
                                    owedEntries = rohanSummary.entries,
                                    transactions = UiScreenshotFixtures.transactions,
                                    accounts = UiScreenshotFixtures.accounts,
                                    bottomContentPadding = 24.dp,
                                    onBack = {},
                                    onUpdateOwed = {},
                                    onDeleteOwed = {},
                                    onSettleOwed = { _, _, _ -> },
                                    onSettlePersonNet = { _, _, _ -> },
                                    onLinkExistingTransaction = { _, _ -> },
                                    onUnlinkSettlement = {},
                                    onSquareOffPerson = {},
                                    onNavigateToOriginalTransaction = {},
                                    amountsHiddenOverride = false,
                                )
                                "add_loan" -> AddLoanScreen(
                                    onBack = {},
                                    onSave = {},
                                )
                                "settings" -> Settings(
                                    accounts = 3,
                                    categories = 8,
                                    activeFdCount = 2,
                                    activeRecurringCount = 4,
                                    bottomContentPadding = 96.dp,
                                    onBack = {},
                                    onAccounts = {},
                                    onCategories = {},
                                    onFixedDeposits = {},
                                    onRecurring = {},
                                    onBudgets = {},
                                    onData = {},
                                    onReminders = {},
                                    onAppearance = {},
                                    onAbout = {},
                                    onSharedExpenses = {},
                                    biometricEnabled = true,
                                    onBiometricPreferenceChange = {},
                                    themeMode = if (darkTheme) AppThemeMode.DARK else AppThemeMode.LIGHT,
                                    trueBlack = trueBlack,
                                    pendingDraftCount = 2,
                                )
                                "about_update" -> AboutScreen(
                                    onBack = {},
                                    updateController = updateAvailableController,
                                )
                                "about_error" -> AboutScreen(
                                    onBack = {},
                                    updateController = unableToCheckController,
                                )
                                "confirm_dialog" -> ExpressiveConfirmationDialog(
                                    title = "Delete loan?",
                                    confirmLabel = "Delete",
                                    message = "This removes the tracked loan and cannot be undone.",
                                    isDestructive = true,
                                    onDismiss = {},
                                    onConfirm = {},
                                )
                            }
                        }
                    }
                }
            }
        }

        // Stage 2: Ledger Home (OLED + Light), Repay sheet, Person Detail + Settle sheet, Add Loan
        compose.onNodeWithTag("LoansCarousel").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "stage2_ledger_home_oled")

        compose.runOnIdle {
            darkTheme = false
            trueBlack = false
        }
        UiCaptureSupport.captureIfRequested(compose, "stage2_ledger_home_light")

        compose.runOnIdle {
            darkTheme = true
            trueBlack = true
        }
        compose.onAllNodesWithText("Repay").onFirst().performClick()
        compose.onNodeWithTag("LoanRepaySheet").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "stage2_loan_repay_sheet", useDialog = true)
        compose.onNodeWithContentDescription("Close repayment sheet").performClick()

        compose.runOnIdle { screen = "person_detail" }
        compose.onNodeWithText("Settle Up (₹4,250.00)").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "stage2_person_detail_oled")
        compose.onNodeWithText("Settle Up (₹4,250.00)").performClick()
        compose.onNodeWithTag("SettleBalanceBottomSheet").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "stage2_settle_up_sheet", useDialog = true)

        compose.runOnIdle { screen = "add_loan" }
        compose.onNodeWithText("Add Loan").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "stage2_add_loan_oled")

        // Stage 3: Settings (OLED + Light)
        compose.runOnIdle { screen = "settings" }
        compose.onNodeWithTag("SettingsLazyColumn").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "stage3_settings_home_oled")
        compose.runOnIdle {
            darkTheme = false
            trueBlack = false
        }
        UiCaptureSupport.captureIfRequested(compose, "stage3_settings_home_light")

        // Stage 4: About Version Checker (Update available & Unable to check at 200% font scale)
        compose.runOnIdle {
            darkTheme = true
            trueBlack = true
            screen = "about_update"
        }
        compose.onNodeWithText("Update available").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "stage4_about_update_available_oled")

        compose.runOnIdle {
            fontScale = 2.0f
            screen = "about_error"
        }
        compose.onNodeWithText("Unable to check").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "stage4_about_unable_check_360dp_200pct")

        // Stage 7: Confirmation Dialog safety contrast
        compose.runOnIdle {
            fontScale = 1.0f
            screen = "confirm_dialog"
        }
        compose.onNodeWithText("Delete loan?").assertIsDisplayed()
        UiCaptureSupport.captureIfRequested(compose, "stage7_confirmation_dialog_oled", useDialog = true)
    }
}
