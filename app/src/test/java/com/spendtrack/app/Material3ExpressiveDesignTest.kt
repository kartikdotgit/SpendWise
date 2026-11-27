package com.spendtrack.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Verifies that Material 3 Expressive theme tokens, motion scheme, shape ramp,
 * and shared expressive UI primitives are wired consistently across app screens.
 */
class Material3ExpressiveDesignTest {

    private fun readMainSource(relativePath: String): String {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/$relativePath"),
            File("app/src/main/java/com/spendtrack/app/$relativePath")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("$relativePath must exist", file)
        return file!!.readText()
    }

    @Test
    fun testThemeUsesExpressiveMotionAndShapes() {
        val theme = readMainSource("ui/theme/Theme.kt")
        assertTrue(theme.contains("MaterialExpressiveTheme("))
        assertTrue(theme.contains("MotionScheme.expressive()"))
        assertTrue(theme.contains("SpendTrackExpressiveShapes"))
        assertTrue(theme.contains("extraExtraLarge ="))
    }

    @Test
    fun testExpressivePrimitivesDefineM3ExpressiveApis() {
        val components = readMainSource("ui/components/ExpressiveComponents.kt")
        assertTrue(components.contains("ButtonGroupDefaults.ConnectedSpaceBetween"))
        assertTrue(components.contains("FilledTonalToggleButton"))
        assertTrue(components.contains("LinearWavyProgressIndicator"))
        assertTrue(components.contains("MaterialShapes."))
        assertTrue(components.contains("ButtonDefaults.shapes()"))
        assertTrue(components.contains("IconButtonDefaults.shapes()"))
    }

    @Test
    fun testAllPrimaryScreensUseExpressiveComponents() {
        val app = readMainSource("ui/SpendTrackApp.kt")
        val dashboardCards = readMainSource("ui/dashboard/DashboardComponents.kt")
        val addTx = readMainSource("ui/transactions/AddTransactionScreen.kt")
        val fd = readMainSource("ui/fd/FixedDepositsScreen.kt")
        val recurring = readMainSource("ui/recurring/RecurringTransactionsScreen.kt")
        val selector = readMainSource("ui/recurring/RecurrenceFrequencySelector.kt")
        val importer = readMainSource("importer/ui/ImportScreen.kt")
        val dialogs = readMainSource("ui/spending/DateFilterDialogs.kt")

        assertTrue(app.contains("ExpressiveScreenHeader("))
        assertTrue(app.contains("ExpressiveConnectedButtonGroup("))
        assertTrue(app.contains("ExpressiveWavyProgressBar("))
        assertTrue(app.contains("ExpressiveEmptyStateCard("))

        assertTrue(dashboardCards.contains("ExpressiveWavyProgressBar("))
        assertTrue(dashboardCards.contains("ExpressiveEmptyStateCard("))

        assertTrue(addTx.contains("ExpressiveScreenHeader("))
        assertTrue(addTx.contains("ExpressiveConnectedButtonGroup("))
        assertTrue(addTx.contains("ExpressiveSelectionField("))

        assertTrue(fd.contains("ExpressiveScreenHeader("))
        assertTrue(fd.contains("ExpressiveConnectedButtonGroup("))

        assertTrue(recurring.contains("ExpressiveScreenHeader("))
        assertTrue(recurring.contains("ExpressiveConnectedButtonGroup("))
        assertTrue(selector.contains("ExpressiveConnectedButtonGroup("))

        assertTrue(importer.contains("ContainedLoadingIndicator("))
        assertTrue(importer.contains("ExpressiveConnectedButtonGroup("))
        assertTrue(importer.contains("ExpressiveTonalIconBadge("))

        assertTrue(dialogs.contains("ExpressiveDateButton("))
        assertTrue(dialogs.contains("extraExtraLarge"))
    }

    @Test
    fun testDesignEngineeringMotionAndSettingsAesthetics() {
        val motion = readMainSource("ui/animation/SpendTrackMotion.kt")
        val app = readMainSource("ui/SpendTrackApp.kt")

        assertTrue(motion.contains("graphicsLayer"))
        assertTrue(motion.contains("ScaleRow"))
        assertTrue(motion.contains("ScaleButton"))
        assertTrue(motion.contains("ScaleIcon"))

        assertTrue(app.contains("private fun settingsSegmentShape("))
        assertTrue(app.contains("private fun SettingsCountPill("))
        assertTrue(app.contains("SettingsRow(") && app.contains("icon = Icons.Outlined.Palette"))
    }

    @Test
    fun testWidgetsUseExpressiveUiRealProgressBarsAndAtLeastThreeTopBudgets() {
        val widget = readMainSource("widget/SpendTrackWidget.kt")
        val quickWidget = readMainSource("widget/SpendTrackQuickActionWidget.kt")
        val provider = readMainSource("widget/WidgetDataProvider.kt")

        assertTrue(widget.contains("cornerRadius(28.dp)"))
        assertTrue(widget.contains("LinearProgressIndicator("))
        assertTrue(widget.contains("ColorFilter.tint("))
        assertTrue(widget.contains("resolvedTopBudgets().take(3)"))
        assertTrue(widget.contains("val maxBudgets = if (isExpanded) 4 else 3"))
        assertFalse(widget.contains("text = \"+ Add\""))

        assertTrue(quickWidget.contains("cornerRadius(28.dp)"))
        assertTrue(quickWidget.contains("QuickActionPill("))
        assertTrue(quickWidget.contains("ColorFilter.tint("))

        assertTrue(provider.contains("limit = 4"))
    }

    @Test
    fun testGeminiQuickCaptureWidgetLayoutAndRegistration() {
        val geminiWidget = readMainSource("widget/SpendTrackGeminiActionWidget.kt")
        val updater = readMainSource("widget/SpendTrackWidgetUpdater.kt")

        assertTrue(geminiWidget.contains("cornerRadius(28.dp)"))
        assertTrue(geminiWidget.contains("cornerRadius(36.dp)"))
        assertTrue(geminiWidget.contains("heroPillHeight"))
        assertTrue(geminiWidget.contains("wrapContentHeight()"))
        assertTrue(geminiWidget.contains("Alignment.Center"))
        assertTrue(geminiWidget.contains("outerPadding"))
        assertFalse(geminiWidget.contains("ic_spendtrack"))
        assertFalse(geminiWidget.contains("ic_widget_add"))
        assertTrue(geminiWidget.contains("ic_widget_expense"))
        assertTrue(geminiWidget.contains("\"Add Expense\""))
        assertTrue(geminiWidget.contains("QuickActionPill("))
        assertTrue(geminiWidget.contains("label = \"Income\""))
        assertTrue(geminiWidget.contains("label = \"Transfer\""))
        assertTrue(geminiWidget.contains("action = \"add_expense\""))
        assertTrue(geminiWidget.contains("action = \"add_income\""))
        assertTrue(geminiWidget.contains("action = \"add_transfer\""))
        assertTrue(geminiWidget.contains("ColorFilter.tint("))

        assertTrue(updater.contains("SpendTrackGeminiActionWidget().updateAll"))
        assertTrue(updater.contains("SpendTrackAllCardsGaugeWidget().updateAll"))
        assertTrue(updater.contains("SpendTrackCardGaugeWidget().updateAll"))

        val manifestCandidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        )
        val manifest = manifestCandidates.first { it.exists() }.readText()
        assertTrue(manifest.contains("SpendTrackGeminiActionWidgetReceiver"))
        assertTrue(manifest.contains("spendtrack_gemini_action_widget_info"))
        assertTrue(manifest.contains("SpendTrackAllCardsGaugeWidgetReceiver"))
        assertTrue(manifest.contains("spendtrack_all_cards_gauge_widget_info"))
        assertTrue(manifest.contains("SpendTrackCardGaugeWidgetReceiver"))
        assertTrue(manifest.contains("spendtrack_card_gauge_widget_info"))
        assertTrue(manifest.contains("CardWidgetConfigActivity"))
    }

    @Test
    fun testCreditCardMeterGaugeWidgetsStructure() {
        val allWidget = readMainSource("widget/SpendTrackAllCardsGaugeWidget.kt")
        val specificWidget = readMainSource("widget/SpendTrackCardGaugeWidget.kt")
        val renderer = readMainSource("widget/CardGaugeBitmapRenderer.kt")
        val config = readMainSource("widget/CardWidgetConfigActivity.kt")

        assertTrue(allWidget.contains("CardGaugeBitmapRenderer.render"))
        assertTrue(allWidget.contains("All Credit Cards"))
        assertTrue(specificWidget.contains("CardWidgetPreferences.getSelectedCardId"))
        assertTrue(specificWidget.contains("CardWidgetConfigActivity::class.java"))
        assertTrue(renderer.contains("RECOMMENDED_STOP_FRACTION"))
        assertTrue(renderer.contains("\"30%\""))
        assertTrue(config.contains("Choose Credit Card"))
    }
}
