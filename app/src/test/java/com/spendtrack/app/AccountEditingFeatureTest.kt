package com.spendtrack.app

import com.spendtrack.app.ui.animation.SpendTrackMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AccountEditingFeatureTest {

    private fun readMain(relPath: String): String = listOf(
        File("src/main/java/com/spendtrack/app/$relPath"),
        File("app/src/main/java/com/spendtrack/app/$relPath"),
    ).first { it.exists() }.readText()

    @Test
    fun editAccountScreenReplacesManageDialogAndMatchesEditLoanStructure() {
        val accountsSource = readMain("ui/screens/AccountsCategoriesBudgetsScreens.kt")
        val appSource = readMain("ui/SpendTrackApp.kt")

        // Dedicated full-screen Edit Account route wired in SpendTrackApp
        assertTrue(appSource.contains("EDIT_ACCOUNT"))
        assertTrue(appSource.contains("EditAccountScreen("))
        assertTrue(appSource.contains("accountEditReturnOverlay"))
        assertTrue(appSource.contains("cardPaymentReturnOverlay"))
        assertFalse(accountsSource.contains("AccountManageDialog"))
        assertFalse(accountsSource.contains("\"Manage account\""))

        // EditAccountScreen matches EditLoanScreen Scaffold + TopAppBar + Save Changes bottomBar + Switch + ₹ prefixes
        assertTrue(accountsSource.contains("internal fun EditAccountScreen("))
        val editAccountSource = accountsSource
            .substringAfter("internal fun EditAccountScreen(")
            .substringBefore("private fun CategoryManageDialog(")
        assertTrue(editAccountSource.contains("TopAppBar("))
        assertTrue(editAccountSource.contains("text = \"Edit Account\""))
        assertTrue(editAccountSource.contains("text = \"Save Changes\""))
        assertTrue(editAccountSource.contains("contentDescription = \"Delete account\""))
        assertTrue(editAccountSource.contains("prefix = { Text(\"₹\") }"))

        // Cleaned single-line labels & grouped section headers
        assertTrue(editAccountSource.contains("ExpressiveSettingsSectionHeader(\"Details\")"))
        assertTrue(editAccountSource.contains("ExpressiveSettingsSectionHeader(\"Balance\")"))
        assertTrue(editAccountSource.contains("ExpressiveSettingsSectionHeader(\"Card Terms\")"))
        assertTrue(editAccountSource.contains("ExpressiveSettingsSectionHeader(\"Interest\")"))
        assertTrue(editAccountSource.contains("ExpressiveSettingsSectionHeader(\"Settings\")"))
        assertTrue(editAccountSource.contains("\"Last 4 digits (optional)\""))
        assertTrue(editAccountSource.contains("\"Current balance\""))
        assertTrue(editAccountSource.contains("\"Current outstanding\""))
        assertTrue(editAccountSource.contains("\"Minimum balance (AMB)\""))
        assertTrue(editAccountSource.contains("\"Credit limit\""))
        assertFalse(editAccountSource.contains("(₹)"))
        assertFalse(editAccountSource.contains("Account last 4 digits"))

        // Settings cards & segmented frequency selector
        assertTrue(accountsSource.contains("role = Role.Switch"))
        assertTrue(editAccountSource.contains("Text(\"Default account\""))
        assertTrue(editAccountSource.contains("\"Mark as Slice Atom\""))
        assertTrue(editAccountSource.contains("ExpressiveConnectedButtonGroup("))
        assertTrue(editAccountSource.contains("parsePercentBps(interestRate)"))
    }

    @Test
    fun editAccountOverlayTransitionsClassifyOpenDismissPushAndPopCorrectly() {
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.OPEN,
            SpendTrackMotion.classifyOverlayTransition("NONE", "EDIT_ACCOUNT"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.DISMISS,
            SpendTrackMotion.classifyOverlayTransition("EDIT_ACCOUNT", "NONE"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.PUSH,
            SpendTrackMotion.classifyOverlayTransition("ACCOUNTS", "EDIT_ACCOUNT"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.POP,
            SpendTrackMotion.classifyOverlayTransition("EDIT_ACCOUNT", "ACCOUNTS"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.PUSH,
            SpendTrackMotion.classifyOverlayTransition("EDIT_ACCOUNT", "CARD_PAYMENT"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.POP,
            SpendTrackMotion.classifyOverlayTransition("CARD_PAYMENT", "EDIT_ACCOUNT"),
        )
    }
}
