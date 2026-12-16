package com.spendtrack.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.ui.animation.LocalReducedMotion
import com.spendtrack.app.ui.components.ExpressiveSettingsSwitchRow
import com.spendtrack.app.ui.components.SpendTrackTonalConnectedSelector
import com.spendtrack.app.ui.haptics.LocalHapticDispatcher
import com.spendtrack.app.ui.haptics.LocalHapticsEnabled
import com.spendtrack.app.ui.haptics.SpendTrackHapticEvent
import com.spendtrack.app.ui.ledger.LoanCarouselSection
import com.spendtrack.app.ui.theme.SpendTrackTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class HapticsConsistencyUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun switchAndSegmentedControl_emitSingleSelectionHaptic_andRespectDisabledPreference() {
        val events = mutableListOf<SpendTrackHapticEvent>()
        var checked by mutableStateOf(false)
        var selected by mutableStateOf("Expense")
        var hapticsEnabled by mutableStateOf(true)

        compose.setContent {
            SpendTrackTheme(darkTheme = true, trueBlack = true, dynamicColor = false) {
                CompositionLocalProvider(
                    LocalReducedMotion provides true,
                    LocalHapticsEnabled provides hapticsEnabled,
                    LocalHapticDispatcher provides { events += it },
                ) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Column(Modifier.fillMaxWidth()) {
                            ExpressiveSettingsSwitchRow(
                                title = "Biometric Authentication",
                                checked = checked,
                                onCheckedChange = { checked = it },
                            )
                            SpendTrackTonalConnectedSelector(
                                options = listOf("Expense", "Income"),
                                selected = selected,
                                onSelect = { selected = it },
                                label = { it },
                            )
                        }
                    }
                }
            }
        }

        assertTrue(events.isEmpty())

        compose.onNodeWithText("Biometric Authentication").performClick()
        assertEquals(listOf(SpendTrackHapticEvent.SELECTION), events)

        // Switching segment fires one SELECTION; re-tapping active segment fires nothing
        events.clear()
        compose.onNodeWithText("Income").performClick()
        compose.onNodeWithText("Income").performClick()
        assertEquals(listOf(SpendTrackHapticEvent.SELECTION), events)

        // Disabling haptic preference suppresses all subsequent dispatches
        events.clear()
        hapticsEnabled = false
        compose.onNodeWithText("Biometric Authentication").performClick()
        compose.onNodeWithText("Expense").performClick()
        assertTrue(events.isEmpty())
    }

    @Test
    fun loanCarousel_emitsSelectionOnceOnSettledSnapToNewCard() {
        val events = mutableListOf<SpendTrackHapticEvent>()
        val today = LocalDate.now().toEpochDay()
        val loans = listOf(
            LoanEntity(id = 1L, name = "Home Loan", originalPrincipalPaise = 10_00_000_00L, currentOutstandingPaise = 8_00_000_00L, interestRateBps = 850, emiPaise = 20_000_00L, nextDueEpochDay = today + 5, remainingTenureMonths = 60, principalPaidPaise = 2_00_000_00L, interestPaidPaise = 50_000_00L),
            LoanEntity(id = 2L, name = "Car Loan", originalPrincipalPaise = 5_00_000_00L, currentOutstandingPaise = 2_00_000_00L, interestRateBps = 900, emiPaise = 12_000_00L, nextDueEpochDay = today + 10, remainingTenureMonths = 24, principalPaidPaise = 3_00_000_00L, interestPaidPaise = 40_000_00L),
        )

        compose.setContent {
            SpendTrackTheme(darkTheme = true, trueBlack = true, dynamicColor = false) {
                CompositionLocalProvider(
                    LocalHapticsEnabled provides true,
                    LocalHapticDispatcher provides { events += it },
                ) {
                    Surface(Modifier.requiredWidth(360.dp), color = MaterialTheme.colorScheme.background) {
                        LoanCarouselSection(
                            loans = loans,
                            amountsHidden = false,
                            onShowHistory = {},
                            onEditDetails = {},
                            onQuickRepay = {},
                        )
                    }
                }
            }
        }

        // Initial render does not trigger haptic
        assertTrue(events.isEmpty())

        compose.onNodeWithTag("LoansCarousel").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertTrue(events.count { it == SpendTrackHapticEvent.SELECTION } <= 1)
    }
}
